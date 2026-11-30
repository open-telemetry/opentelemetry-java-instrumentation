/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.executors;

import static io.opentelemetry.javaagent.instrumentation.executors.VirtualFieldHelper.CALLABLE_PROPAGATED_CONTEXT;
import static io.opentelemetry.javaagent.instrumentation.executors.VirtualFieldHelper.FORKJOINTASK_PROPAGATED_CONTEXT;
import static io.opentelemetry.javaagent.instrumentation.executors.VirtualFieldHelper.RUNNABLE_PROPAGATED_CONTEXT;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.bootstrap.executors.ExecutorAdviceHelper;
import java.util.concurrent.Callable;
import java.util.concurrent.ForkJoinTask;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ForkJoinTaskAdviceTest {
  private static final ContextKey<String> KEY = ContextKey.named("task-context");

  @ParameterizedTest
  @CsvSource({
    "true, true, true, fork",
    "false, true, true, runnable",
    "false, false, true, callable",
    "false, false, false, ambient"
  })
  void selectsFirstContextAndConsumesAllPropagation(
      boolean fork, boolean runnable, boolean callable, String expected) {
    TestTask task = new TestTask();
    if (fork) {
      ExecutorAdviceHelper.attachContextToTask(
          Context.root().with(KEY, "fork"), FORKJOINTASK_PROPAGATED_CONTEXT, task);
    }
    if (runnable) {
      ExecutorAdviceHelper.attachContextToTask(
          Context.root().with(KEY, "runnable"), RUNNABLE_PROPAGATED_CONTEXT, task);
    }
    if (callable) {
      ExecutorAdviceHelper.attachContextToTask(
          Context.root().with(KEY, "callable"), CALLABLE_PROPAGATED_CONTEXT, task);
    }

    Context original = Context.current();
    Context ambient = original.with(KEY, "ambient");
    try (Scope ignored = ambient.makeCurrent()) {
      try (Scope scope = JavaForkJoinTaskInstrumentation.ForkJoinTaskAdvice.enter(task)) {
        assertThat(Context.current().get(KEY)).isEqualTo(expected);
        if (fork || runnable || callable) {
          assertThat(scope).isNotNull();
        } else {
          assertThat(scope).isNull();
        }
      }
      assertThat(Context.current()).isSameAs(ambient);
      assertThat(FORKJOINTASK_PROPAGATED_CONTEXT.get(task)).isNull();
      assertThat(RUNNABLE_PROPAGATED_CONTEXT.get(task)).isNull();
      assertThat(CALLABLE_PROPAGATED_CONTEXT.get(task)).isNull();
      assertThat(JavaForkJoinTaskInstrumentation.ForkJoinTaskAdvice.enter(task)).isNull();
    }
    assertThat(Context.current()).isSameAs(original);
  }

  private static class TestTask extends ForkJoinTask<Void> implements Runnable, Callable<Void> {
    private static final long serialVersionUID = 1L;

    @Override
    public Void getRawResult() {
      return null;
    }

    @Override
    protected void setRawResult(Void value) {}

    @Override
    protected boolean exec() {
      return true;
    }

    @Override
    public void run() {}

    @Override
    public Void call() {
      return null;
    }
  }
}
