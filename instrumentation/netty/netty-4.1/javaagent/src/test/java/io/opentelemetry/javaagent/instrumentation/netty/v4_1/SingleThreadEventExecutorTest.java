/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v4_1;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.netty.util.concurrent.DefaultEventExecutor;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class SingleThreadEventExecutorTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void restoresContextWhenThreadStartFails() {
    RejectedExecutionException failure = new RejectedExecutionException("thread start rejected");
    Executor executor =
        task -> {
          throw failure;
        };
    // The rejecting executor never starts a thread, so there is no thread to shut down.
    DefaultEventExecutor eventExecutor = new DefaultEventExecutor(executor);
    testing.runWithSpan(
        "parent",
        () -> {
          assertThatThrownBy(() -> eventExecutor.execute(() -> {})).isSameAs(failure);
          testing.runWithSpan("after failure", () -> {});
        });

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasNoParent(),
                span -> span.hasName("after failure").hasParent(trace.getSpan(0))));
  }
}
