/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.ContextStorage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.util.ContextStorageCloser;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.extension.RegisterExtension;

@EnabledIfSystemProperty(
    named = "otel.javaagent.testing.strict-context-stressor-millis",
    matches = "1")
class StrictStressorTest {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void retriesUntilAsyncScopeIsClosed() throws Exception {
    Class<?> restorerClass =
        Class.forName(
            "io.opentelemetry.instrumentation.testing.util.ContextStorageCloser$ContextRestorer");
    Method create = restorerClass.getDeclaredMethod("create", ContextStorage.class);
    create.setAccessible(true);
    assertThat(create.invoke(null, ContextStorage.get())).isNotNull();

    ExecutorService worker = Executors.newSingleThreadExecutor();
    ExecutorService closer = Executors.newSingleThreadExecutor();
    CountDownLatch opened = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try {
      Future<?> scope =
          worker.submit(() -> {
            try (Scope ignored =
                Context.root().with(ContextKey.named("stressor"), "open").makeCurrent()) {
              opened.countDown();
              release.await();
            }
            return null;
          });
      assertThat(opened.await(10, SECONDS)).isTrue();
      Future<?> cleanup =
          closer.submit(() -> {
            ContextStorageCloser.close(ContextStorage.get());
            return null;
          });
      assertThatThrownBy(() -> cleanup.get(300, MILLISECONDS)).isInstanceOf(TimeoutException.class);
      release.countDown();
      scope.get(10, SECONDS);
      cleanup.get(10, SECONDS);
    } finally {
      release.countDown();
      worker.shutdownNow();
      closer.shutdownNow();
      assertThat(worker.awaitTermination(10, SECONDS)).isTrue();
      assertThat(closer.awaitTermination(10, SECONDS)).isTrue();
    }
  }
}
