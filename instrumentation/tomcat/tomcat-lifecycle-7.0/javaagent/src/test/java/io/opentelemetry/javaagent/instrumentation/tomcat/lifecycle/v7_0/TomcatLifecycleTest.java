/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.byLessThan;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.catalina.Context;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.core.ContainerBase;
import org.apache.catalina.core.StandardContext;
import org.apache.catalina.startup.Tomcat;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

class TomcatLifecycleTest {

  @RegisterExtension
  static final AgentInstrumentationExtension testing = AgentInstrumentationExtension.create();

  private static final AttributeKey<String> TOMCAT_CONTEXT =
      AttributeKey.stringKey("tomcat.context");

  @TempDir private Path baseDir;

  private Tomcat tomcat = null;

  @BeforeEach
  void before() throws Exception {
    tomcat = newTomcat();
  }

  @AfterEach
  void after() throws Exception {
    stopQuietly(tomcat);
  }

  @Test
  void server_startup() throws Exception {
    long before = System.nanoTime();
    tomcat.start();
    long elapsedNanos = System.nanoTime() - before;

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("Tomcat startup").hasKind(SpanKind.INTERNAL).hasNoParent()));

    SpanData span = testing.spans().get(0);
    long spanNanos = span.getEndEpochNanos() - span.getStartEpochNanos();
    // the span duration should be within 100ms of what we observed
    assertThat(spanNanos)
        .isPositive()
        .isLessThanOrEqualTo(elapsedNanos)
        // the span duration should be close enough to what we observed and what is being reported
        // in the logs
        .isCloseTo(elapsedNanos, byLessThan(MILLISECONDS.toNanos(100)));
  }

  @Test
  void server_shutdown() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);

    tomcat.stop();
    tomcat.destroy();

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("Tomcat startup").hasKind(SpanKind.INTERNAL).hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("Tomcat shutdown").hasKind(SpanKind.INTERNAL).hasNoParent()));
  }

  @Test
  void server_shutdown_afterFailedStart() throws Exception {
    Tomcat tomcat = newTomcat();
    tomcat
        .getServer()
        .addLifecycleListener(event -> {
          if (Lifecycle.START_EVENT.equals(event.getType())) {
            throw new IllegalStateException("startup failure");
          }
        });

    // the server ends up in the FAILED state, which is also a valid state to stop from
    assertThatThrownBy(tomcat::start).isInstanceOf(LifecycleException.class);
    try {
      tomcat.getServer().stop();
    } catch (LifecycleException ignored) {
      // some Tomcat versions fail to stop children that were never started, the span is still
      // created
    }
    // no destroy(): on a FAILED server some Tomcat versions call stop() again from destroy()
    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("Tomcat startup").hasStatus(StatusData.error())),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("Tomcat shutdown")));
  }

  @Test
  void server_shutdown_neverStarted_noSpan() throws Exception {
    Tomcat tomcat = newTomcat();
    tomcat.getServer().stop();
    tomcat.destroy();
    assertThat(testing.spans()).isEmpty();
  }

  @Test
  void server_startAndStop_alreadyInState_noSpan() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);
    // starting an already started server does nothing
    tomcat.getServer().start();
    assertThat(testing.spans()).hasSize(1);

    tomcat.stop();
    testing.waitForTraces(2);
    // stopping an already stopped server does nothing
    tomcat.getServer().stop();
    tomcat.destroy();
    assertThat(testing.spans()).hasSize(2);
  }

  @Test
  void server_startup_reentrantStartFromListener_singleSpan() throws Exception {
    AtomicBoolean reentered = new AtomicBoolean();
    tomcat
        .getServer()
        .addLifecycleListener(event -> {
          if (event.getType().equals(Lifecycle.BEFORE_START_EVENT)
              && event.getLifecycle() == tomcat.getServer()
              && reentered.compareAndSet(false, true)) {
            try {
              // the server is in STARTING_PREP state, Tomcat ignores this call
              tomcat.getServer().start();
            } catch (LifecycleException e) {
              throw new IllegalStateException(e);
            }
          }
        });

    tomcat.start();
    testing.waitForTraces(1);

    assertThat(reentered).isTrue();
    assertThat(testing.spans()).hasSize(1);
    assertThat(testing.spans().get(0).getName()).isEqualTo("Tomcat startup");
  }

  @Test
  void context_deployAndUndeploy() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);

    Context context = tomcat.addContext("/app", newDocBase());
    testing.waitForTraces(2);
    tomcat.getHost().removeChild(context);

    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("Tomcat startup")),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("Tomcat deploy")
                    .hasKind(SpanKind.INTERNAL)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(equalTo(TOMCAT_CONTEXT, "/app"))),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("Tomcat undeploy")
                    .hasKind(SpanKind.INTERNAL)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(equalTo(TOMCAT_CONTEXT, "/app"))));
  }

  @Test
  void context_deploy_registeredBeforeServerStart() throws Exception {
    // embedded Tomcat registers applications before starting the server: the host starts them
    // directly when it starts, without any addChild call
    tomcat.addContext("/app", newDocBase());
    tomcat.start();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("Tomcat startup").hasNoParent(),
            span ->
                span.hasName("Tomcat deploy")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(equalTo(TOMCAT_CONTEXT, "/app"))));
  }

  @Test
  void context_undeploy_stopThenRemove_singleSpan() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);

    Context context = tomcat.addContext("/app", newDocBase());
    long stopDelayMillis = 200;
    // only the first stop is slow: old Tomcat versions fail to stop and then stop again when
    // removed
    AtomicBoolean firstStop = new AtomicBoolean(true);
    context.addLifecycleListener(event -> {
      if (Lifecycle.STOP_EVENT.equals(event.getType()) && firstStop.getAndSet(false)) {
        sleep(stopDelayMillis);
      }
    });
    testing.waitForTraces(2);

    // like the Tomcat manager application: the context is stopped while its host is still started,
    // then removed
    boolean stopFailed = false;
    try {
      context.stop();
    } catch (LifecycleException e) {
      // old Tomcat versions fail to stop the web application class loader with recent JDKs
      stopFailed = true;
    }
    tomcat.getHost().removeChild(context);

    testing.waitForTraces(3);
    List<SpanData> undeploys =
        testing.spans().stream()
            .filter(span -> span.getName().equals("Tomcat undeploy"))
            .collect(toList());
    // the slow stop of the application must be part of the undeploy span
    assertThat(undeploys).isNotEmpty();
    assertThat(undeploys.get(0).getEndEpochNanos() - undeploys.get(0).getStartEpochNanos())
        .isGreaterThanOrEqualTo(MILLISECONDS.toNanos(stopDelayMillis));
    if (!stopFailed) {
      // removing a context that is already stopped must not report a second undeploy
      assertThat(undeploys).hasSize(1);
    }
  }

  @Test
  void context_deploy_startOfRegisteredContextOnRunningHost() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);

    // like the Tomcat manager application starting an application that is registered but stopped:
    // the host is running and context.start() is called directly, without addChild
    ((ContainerBase) tomcat.getHost()).setStartChildren(false);
    Context context = tomcat.addContext("/app", newDocBase());
    ((ContainerBase) tomcat.getHost()).setStartChildren(true);
    assertThat(context.getState().isAvailable()).isFalse();
    assertThat(testing.spans()).hasSize(1);

    context.start();

    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("Tomcat startup")),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("Tomcat deploy")
                    .hasKind(SpanKind.INTERNAL)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(equalTo(TOMCAT_CONTEXT, "/app"))));
  }

  @Test
  void context_reload_singleSpan() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);
    Context context = tomcat.addContext("/app", newDocBase());
    testing.waitForTraces(2);

    try {
      ((StandardContext) context).reload();
    } catch (IllegalStateException e) {
      // old Tomcat versions fail to stop the web application class loader with recent JDKs
    }

    // the stop and start of the reload are not reported as an undeploy and a deploy
    testing.waitForTraces(3);
    List<SpanData> reloads =
        testing.spans().stream()
            .filter(span -> span.getName().equals("Tomcat reload"))
            .collect(toList());
    assertThat(reloads).hasSize(1);
    SpanData reload = reloads.get(0);
    assertThat(reload.getKind()).isEqualTo(SpanKind.INTERNAL);
    assertThat(reload.getParentSpanContext().isValid()).isFalse();
    assertThat(reload.getAttributes().get(TOMCAT_CONTEXT)).isEqualTo("/app");
    List<String> names = testing.spans().stream().map(SpanData::getName).collect(toList());
    assertThat(names).containsExactlyInAnyOrder("Tomcat startup", "Tomcat deploy", "Tomcat reload");
  }

  @Test
  void context_reload_failureWithoutException_error() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);
    StandardContext context = new StandardContext();
    context.setName("/reloaded");
    context.setPath("/reloaded");
    context.setDocBase(newDocBase());
    context.addLifecycleListener(new Tomcat.FixContextListener());
    // a failure on the start of the reload does not make Tomcat throw
    AtomicBoolean failStart = new AtomicBoolean();
    context.addLifecycleListener(event -> {
      if (Lifecycle.BEFORE_START_EVENT.equals(event.getType()) && failStart.get()) {
        throw new IllegalStateException("start failure");
      }
    });
    tomcat.getHost().addChild(context);
    testing.waitForTraces(2);
    failStart.set(true);

    try {
      context.reload();
    } catch (IllegalStateException e) {
      // old Tomcat versions fail to stop the web application class loader with recent JDKs
    }

    testing.waitForTraces(3);
    SpanData reload =
        testing.spans().stream()
            .filter(span -> span.getName().equals("Tomcat reload"))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no reload span"));
    assertThat(reload.getStatus()).isEqualTo(StatusData.error());
  }

  @Test
  void context_undeploy_stopFailureWhileRemoving_error() throws Exception {
    assertUndeployFailureWhileRemoving(Lifecycle.STOP_EVENT, "stop-failure-marker");
  }

  @Test
  void context_undeploy_destroyFailureWhileRemoving_error() throws Exception {
    assertUndeployFailureWhileRemoving(Lifecycle.AFTER_DESTROY_EVENT, "destroy-failure-marker");
  }

  // Tomcat catches and logs the failures of stop and destroy when removing a context from its host
  private void assertUndeployFailureWhileRemoving(String failingEvent, String marker)
      throws Exception {
    tomcat.start();
    testing.waitForTraces(1);

    Context context = tomcat.addContext("/app", newDocBase());
    context.addLifecycleListener(event -> {
      if (failingEvent.equals(event.getType())) {
        throw new IllegalStateException(marker);
      }
    });
    testing.waitForTraces(2);

    tomcat.getHost().removeChild(context);

    testing.waitForTraces(3);
    List<SpanData> undeploys =
        testing.spans().stream()
            .filter(span -> span.getName().equals("Tomcat undeploy"))
            .collect(toList());
    assertThat(undeploys).hasSize(1);
    SpanData undeploy = undeploys.get(0);
    assertThat(undeploy.getStatus()).isEqualTo(StatusData.error());
    List<String> stacktraces =
        undeploy.getEvents().stream()
            .filter(event -> event.getName().equals("exception"))
            .map(event -> event.getAttributes().get(stringKey("exception.stacktrace")))
            .collect(toList());
    assertThat(stacktraces).isNotEmpty();
    // old Tomcat versions fail to stop the web application class loader with recent JDKs, and
    // then never get to the destroy phase
    boolean stopFailedForOtherReason =
        !failingEvent.equals(Lifecycle.STOP_EVENT)
            && stacktraces.stream().anyMatch(trace -> trace.contains("Failed to stop component"));
    if (!stopFailedForOtherReason) {
      assertThat(stacktraces).anyMatch(trace -> trace.contains(marker));
    }
  }

  @Test
  void context_undeploy_duringServerShutdown() throws Exception {
    tomcat.addContext("/app", newDocBase());
    tomcat.start();
    testing.waitForTraces(1);

    stopQuietly(tomcat);

    // the context is stopped by the host, it is not removed from it until the server is destroyed
    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("Tomcat startup"), span -> span.hasName("Tomcat deploy")),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("Tomcat shutdown"),
                span ->
                    span.hasName("Tomcat undeploy")
                        .hasParent(trace.getSpan(0))
                        .hasAttributesSatisfyingExactly(equalTo(TOMCAT_CONTEXT, "/app"))));
  }

  @Test
  void context_deploy_failureWithException_error() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);

    StandardContext context = new StandardContext();
    context.setName("/failing");
    context.setPath("/failing");
    context.setDocBase(newDocBase());
    context.addLifecycleListener(event -> {
      if (Lifecycle.BEFORE_START_EVENT.equals(event.getType())) {
        throw new IllegalStateException("deploy failure");
      }
    });

    assertThatThrownBy(() -> tomcat.getHost().addChild(context))
        .isInstanceOf(IllegalStateException.class);

    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("Tomcat startup")),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("Tomcat deploy")
                    .hasStatus(StatusData.error())
                    .hasAttributesSatisfyingExactly(equalTo(TOMCAT_CONTEXT, "/failing"))));
  }

  @Test
  void context_deploy_failureWithoutException_error() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);

    StandardContext context = newContextWithFailingApplicationListener();

    // an application listener that fails to initialize does not make addChild throw: the context
    // is put in the failed state and Tomcat stops it to clean up
    try {
      tomcat.getHost().addChild(context);
    } catch (IllegalStateException ignored) {
      // old Tomcat versions fail to clean up the context with recent JDKs
    }
    assertThat(context.getState().isAvailable()).isFalse();

    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("Tomcat startup")),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("Tomcat deploy")
                    .hasStatus(StatusData.error())
                    .hasAttributesSatisfyingExactly(equalTo(TOMCAT_CONTEXT, "/failing"))));
  }

  @Test
  void context_deploy_failureDuringServerStartup_error() throws Exception {
    StandardContext context = newContextWithFailingApplicationListener();
    // the context is registered before the server is started, the host starts it
    tomcat.getHost().addChild(context);

    try {
      tomcat.start();
    } catch (LifecycleException ignored) {
      // old Tomcat versions fail to clean up the context with recent JDKs, which fails the startup
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("Tomcat startup").hasNoParent(),
            span ->
                span.hasName("Tomcat deploy")
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.error())
                    .hasAttributesSatisfyingExactly(equalTo(TOMCAT_CONTEXT, "/failing"))));
  }

  @Test
  void context_undeploy_cleanupAfterFailedDeploy_noSpan() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);

    StandardContext context =
        new StandardContext() {
          @Override
          protected synchronized void startInternal() throws LifecycleException {
            // like a web application that fails to start: the context is put in the failed state
            // without throwing, then Tomcat stops it to clean up
            setState(LifecycleState.FAILED);
          }
        };
    context.setName("/failing");
    context.setPath("/failing");
    context.setDocBase(newDocBase());

    try {
      tomcat.getHost().addChild(context);
    } catch (RuntimeException ignored) {
      // the cleanup of a context that did not really start may fail
    }

    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("Tomcat startup")),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("Tomcat deploy")
                    .hasStatus(StatusData.error())
                    .hasAttributesSatisfyingExactly(equalTo(TOMCAT_CONTEXT, "/failing"))));
  }

  private StandardContext newContextWithFailingApplicationListener() throws Exception {
    StandardContext context = new StandardContext();
    context.setName("/failing");
    context.setPath("/failing");
    context.setDocBase(newDocBase());
    context.addLifecycleListener(new Tomcat.FixContextListener());
    // the listener class does not exist, which makes the initialization of the listeners fail
    context.addApplicationListener("io.opentelemetry.javaagent.instrumentation.NoSuchListener");
    return context;
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private static void stopQuietly(Tomcat tomcat) throws Exception {
    try {
      tomcat.stop();
      tomcat.destroy();
    } catch (LifecycleException ignored) {
      // old Tomcat versions fail to stop the web application class loader with recent JDKs, and
      // destroying a server that failed to stop would stop it again
    }
  }

  private String newDocBase() throws Exception {
    return Files.createTempDirectory(baseDir, "docbase").toString();
  }

  private Tomcat newTomcat() throws Exception {
    Tomcat tomcat = new Tomcat();
    tomcat.setBaseDir(Files.createDirectories(baseDir.resolve("tomcat")).toString());
    tomcat.setPort(0);
    tomcat.getConnector();
    return tomcat;
  }
}
