/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.byLessThan;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.catalina.Context;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.LifecycleListener;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.core.ContainerBase;
import org.apache.catalina.core.StandardContext;
import org.apache.catalina.startup.Tomcat;
import org.apache.catalina.util.LifecycleBase;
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

  private static final boolean EXPERIMENTAL_ATTRIBUTES =
      Boolean.getBoolean("otel.instrumentation.tomcat-lifecycle.experimental-span-attributes");

  /** The experimental {@code tomcat.context} attribute is only captured when it is enabled. */
  private static String expectedContext(String context) {
    return EXPERIMENTAL_ATTRIBUTES ? context : null;
  }

  private static List<AttributeAssertion> contextAttributes(String context) {
    return EXPERIMENTAL_ATTRIBUTES ? singletonList(equalTo(TOMCAT_CONTEXT, context)) : emptyList();
  }

  @TempDir private Path baseDir;

  private Tomcat tomcat = null;

  @BeforeEach
  void before() throws Exception {
    tomcat = new Tomcat();
    tomcat.setBaseDir(Files.createDirectories(baseDir.resolve("tomcat")).toString());
    tomcat.setPort(0);
    tomcat.getConnector();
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
  void server_startup_failureWithoutException_error() throws Exception {
    disableThrowOnFailure(tomcat);
    LifecycleListener failingListener =
        event -> {
          if (Lifecycle.START_EVENT.equals(event.getType())) {
            throw new IllegalStateException("startup failure");
          }
        };
    tomcat.getServer().addLifecycleListener(failingListener);

    try {
      // the failure is logged: the server is in the FAILED state, but start() returns normally
      tomcat.start();
      assertThat(tomcat.getServer().getState()).isEqualTo(LifecycleState.FAILED);
    } finally {
      // let the teardown of the test stop and destroy the server
      tomcat.getServer().removeLifecycleListener(failingListener);
    }

    testing.waitForTraces(1);
    SpanData startup = singleSpanNamed("Tomcat startup");
    assertThat(startup.getStatus()).isEqualTo(StatusData.error());
  }

  @Test
  void server_shutdown_failureWithoutException_error() throws Exception {
    disableThrowOnFailure(tomcat);
    tomcat.start();
    testing.waitForTraces(1);
    LifecycleListener failingListener =
        event -> {
          if (Lifecycle.STOP_EVENT.equals(event.getType())) {
            throw new IllegalStateException("shutdown failure");
          }
        };
    tomcat.getServer().addLifecycleListener(failingListener);

    try {
      // the failure is logged: the server is in the FAILED state, but stop() returns normally
      tomcat.getServer().stop();
      assertThat(tomcat.getServer().getState()).isEqualTo(LifecycleState.FAILED);
    } finally {
      // the failing listener stops the server before its services: remove it so that the teardown
      // of the test can stop them
      tomcat.getServer().removeLifecycleListener(failingListener);
    }

    testing.waitForTraces(2);
    SpanData shutdown = singleSpanNamed("Tomcat shutdown");
    assertThat(shutdown.getStatus()).isEqualTo(StatusData.error());
  }

  @Test
  void server_shutdown_neverStarted_noSpan() throws Exception {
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

    // old Tomcat versions fail to stop the context and stop it again when destroying it: the
    // undeploy can be reported more than once
    testing.waitForTraces(3);
    SpanData deploy = singleSpanNamed("Tomcat deploy");
    assertThat(deploy.getKind()).isEqualTo(SpanKind.INTERNAL);
    assertThat(deploy.getParentSpanContext().isValid()).isFalse();
    assertThat(deploy.getAttributes().get(TOMCAT_CONTEXT)).isEqualTo(expectedContext("/app"));
    assertThat(spansNamed("Tomcat undeploy"))
        .isNotEmpty()
        .allSatisfy(undeploy -> {
          assertThat(undeploy.getKind()).isEqualTo(SpanKind.INTERNAL);
          assertThat(undeploy.getParentSpanContext().isValid()).isFalse();
          assertThat(undeploy.getAttributes().get(TOMCAT_CONTEXT))
              .isEqualTo(expectedContext("/app"));
          // a clean stop is not an error, even though the context is not available any more
          if (undeploy.getEvents().isEmpty()) {
            assertThat(undeploy.getStatus()).isEqualTo(StatusData.unset());
          } else {
            assertThat(undeploy.getStatus()).isEqualTo(StatusData.error());
          }
        });
  }

  @Test
  void context_undeploy_failureWithoutException_error() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);
    StandardContext context = (StandardContext) tomcat.addContext("/app", newDocBase());
    testing.waitForTraces(2);
    disableThrowOnFailure(context);
    context.addLifecycleListener(event -> {
      if (Lifecycle.AFTER_STOP_EVENT.equals(event.getType())) {
        throw new IllegalStateException("undeploy failure");
      }
    });

    try {
      // the failure is logged: the context is in the FAILED state, but stop() returns normally
      context.stop();
    } catch (LifecycleException ignored) {
      // old Tomcat versions fail to stop the context with recent JDKs
    }
    assertThat(context.getState()).isEqualTo(LifecycleState.FAILED);

    testing.waitForTraces(3);
    assertThat(spansNamed("Tomcat undeploy"))
        .isNotEmpty()
        .allSatisfy(undeploy -> assertThat(undeploy.getStatus()).isEqualTo(StatusData.error()));
  }

  @Test
  void context_attribute_onlyWithExperimentalSpanAttributes() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);

    Context context = tomcat.addContext("/app", newDocBase());
    testing.waitForTraces(2);
    tomcat.getHost().removeChild(context);
    testing.waitForTraces(3);

    assertThat(spansNamed("Tomcat deploy"))
        .isNotEmpty()
        .allSatisfy(span ->
            assertThat(span.getAttributes().asMap().containsKey(TOMCAT_CONTEXT))
                .isEqualTo(EXPERIMENTAL_ATTRIBUTES));
    assertThat(spansNamed("Tomcat undeploy"))
        .isNotEmpty()
        .allSatisfy(span ->
            assertThat(span.getAttributes().asMap().containsKey(TOMCAT_CONTEXT))
                .isEqualTo(EXPERIMENTAL_ATTRIBUTES));
    // the server spans never carry it
    assertThat(singleSpanNamed("Tomcat startup").getAttributes().asMap())
        .doesNotContainKey(TOMCAT_CONTEXT);
  }

  @Test
  void context_deploy_rootContext() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);

    tomcat.addContext("", newDocBase());
    testing.waitForTraces(2);

    assertThat(singleSpanNamed("Tomcat deploy").getAttributes().get(TOMCAT_CONTEXT))
        .isEqualTo(expectedContext("/"));
  }

  @Test
  void context_deploy_parallelDeploymentVersion() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);

    StandardContext context = new StandardContext();
    context.setName("/app##v1");
    context.setPath("/app");
    context.setDocBase(newDocBase());
    context.addLifecycleListener(new Tomcat.FixContextListener());
    tomcat.getHost().addChild(context);
    testing.waitForTraces(2);

    assertThat(singleSpanNamed("Tomcat deploy").getAttributes().get(TOMCAT_CONTEXT))
        .isEqualTo(expectedContext("/app##v1"));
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
                    .hasAttributesSatisfyingExactly(contextAttributes("/app"))));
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
                    .hasAttributesSatisfyingExactly(contextAttributes("/app"))));
  }

  @Test
  void context_reload_undeployThenDeploy() throws Exception {
    tomcat.start();
    testing.waitForTraces(1);
    Context context = tomcat.addContext("/app", newDocBase());
    testing.waitForTraces(2);

    try {
      ((StandardContext) context).reload();
    } catch (IllegalStateException e) {
      // old Tomcat versions fail to stop the web application class loader with recent JDKs
    }

    // the stop of the reload is an undeploy, the start is reported as a deploy if it happens
    testing.waitForTraces(3);
    List<String> names = testing.spans().stream().map(SpanData::getName).collect(toList());
    assertThat(names).startsWith("Tomcat startup", "Tomcat deploy").contains("Tomcat undeploy");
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
                        .hasAttributesSatisfyingExactly(contextAttributes("/app"))));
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
                    .hasAttributesSatisfyingExactly(contextAttributes("/failing"))));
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

    testing.waitForTraces(2);
    SpanData deploy = singleSpanNamed("Tomcat deploy");
    assertThat(deploy.getStatus()).isEqualTo(StatusData.error());
    assertThat(deploy.getAttributes().get(TOMCAT_CONTEXT)).isEqualTo(expectedContext("/failing"));
    // Tomcat stops the failed context to clean up, this is part of the deploy and not an undeploy
    assertThat(spansNamed("Tomcat undeploy")).isEmpty();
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

    testing.waitForTraces(1);
    SpanData startup = singleSpanNamed("Tomcat startup");
    SpanData deploy = singleSpanNamed("Tomcat deploy");
    assertThat(deploy.getParentSpanContext().getSpanId())
        .isEqualTo(startup.getSpanContext().getSpanId());
    assertThat(deploy.getStatus()).isEqualTo(StatusData.error());
    assertThat(deploy.getAttributes().get(TOMCAT_CONTEXT)).isEqualTo(expectedContext("/failing"));
    assertThat(spansNamed("Tomcat undeploy")).isEmpty();
  }

  // Tomcat versions that support it can log the failures of the lifecycle listeners instead of
  // throwing them
  private static void disableThrowOnFailure(Tomcat tomcat) throws Exception {
    disableThrowOnFailure((LifecycleBase) tomcat.getServer());
  }

  private static void disableThrowOnFailure(LifecycleBase lifecycle) throws Exception {
    Method setThrowOnFailure;
    try {
      setThrowOnFailure = LifecycleBase.class.getMethod("setThrowOnFailure", boolean.class);
    } catch (NoSuchMethodException e) {
      assumeTrue(false, "setThrowOnFailure is not supported");
      return;
    }
    setThrowOnFailure.invoke(lifecycle, false);
  }

  private static List<SpanData> spansNamed(String name) {
    return testing.spans().stream().filter(span -> span.getName().equals(name)).collect(toList());
  }

  private static SpanData singleSpanNamed(String name) {
    List<SpanData> spans = spansNamed(name);
    assertThat(spans).hasSize(1);
    return spans.get(0);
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

  private static void stopQuietly(Tomcat tomcat) {
    try {
      // old Tomcat versions fail to stop the web application class loader with recent JDKs: the
      // server is left in the FAILED state, and destroying it would stop it again and report a
      // second shutdown
      tomcat.stop();
      // destroy may not be called if stop throws, this is intentional to prevent a second stop()
      // call
      tomcat.destroy();
    } catch (LifecycleException ignored) {
      // silently ignore errors on stop or destroy
    }
  }

  private String newDocBase() throws IOException {
    return Files.createTempDirectory(baseDir, "docbase").toString();
  }
}
