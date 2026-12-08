/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.byLessThan;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleException;
import org.apache.catalina.startup.Tomcat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;

class TomcatLifecycleTest {

  @RegisterExtension
  static final AgentInstrumentationExtension testing = AgentInstrumentationExtension.create();

  @TempDir Path baseDir;

  @Test
  void serverStartupSpan() throws Exception {
    Tomcat tomcat = newTomcat();
    long before = System.nanoTime();
    tomcat.start();
    long elapsedNanos = System.nanoTime() - before;
    try {
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              span -> span.hasName("Tomcat startup").hasKind(SpanKind.INTERNAL).hasNoParent()));

      SpanData span = testing.spans().get(0);
      long spanNanos = span.getEndEpochNanos() - span.getStartEpochNanos();
      // the span duration should be within 100ms of what we observed
      assertThat(spanNanos)
          .isPositive()
          .isLessThanOrEqualTo(elapsedNanos)
          // the span duration should be close enough to what we observed and what is being reported in the logs
          .isCloseTo(elapsedNanos, byLessThan(MILLISECONDS.toNanos(100)));
    } finally {
      tomcat.stop();
      tomcat.destroy();
    }
  }

  @Test
  void serverShutdownSpan() throws Exception {
    Tomcat tomcat = newTomcat();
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
  void stoppingFailedServerIsNamedShutdown() throws Exception {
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
  void stoppingNeverStartedServerDoesNotCreateSpan() throws Exception {
    Tomcat tomcat = newTomcat();
    tomcat.getServer().stop();
    tomcat.destroy();
    assertThat(testing.spans()).isEmpty();
  }

  @Test
  void noopStartAndStopDoNotCreateSpans() throws Exception {
    Tomcat tomcat = newTomcat();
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

  private Tomcat newTomcat() throws Exception {
    Tomcat tomcat = new Tomcat();
    tomcat.setBaseDir(Files.createDirectories(baseDir.resolve("tomcat")).toString());
    tomcat.setPort(0);
    tomcat.getConnector();
    return tomcat;
  }
}
