/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.util;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextStorage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.bootstrap.FiberContextStorage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

class ContextStorageCloserTest {

  @Test
  void findsStrictStorageInsideFiberAndStressor() throws Exception {
    Class<?> strictClass = Class.forName("io.opentelemetry.context.StrictContextStorage");
    Method create = strictClass.getDeclaredMethod("create", ContextStorage.class);
    create.setAccessible(true);
    ContextStorage strict = (ContextStorage) create.invoke(null, ContextStorage.defaultStorage());

    Class<?> stressorClass =
        Class.forName("io.opentelemetry.javaagent.tooling.AgentInstaller$StrictContextStressor");
    Constructor<?> constructor =
        stressorClass.getDeclaredConstructor(ContextStorage.class, int.class);
    constructor.setAccessible(true);
    ContextStorage stressor = (ContextStorage) constructor.newInstance(strict, 0);

    FiberContextStorage fiber = new FiberContextStorage(stressor);
    Object found = ContextStorageCloser.ContextRestorer.unwrapAgentContextStorage(fiber);
    assertThat(found).isSameAs(strict);

    ExecutorService worker = Executors.newSingleThreadExecutor();
    CountDownLatch opened = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try {
      Future<?> future =
          worker.submit(() -> {
            try (Scope ignored = strict.attach(Context.root())) {
              opened.countDown();
              release.await();
            }
            return null;
          });
      assertThat(opened.await(10, SECONDS)).isTrue();
      ContextStorageCloser.ContextRestorer restorer =
          ContextStorageCloser.ContextRestorer.create((ContextStorage) found);
      assertThat(restorer).isNotNull();
      assertThatThrownBy(() -> restorer.runWithRestore(fiber)).isInstanceOf(AssertionError.class);
      release.countDown();
      future.get(10, SECONDS);
      assertThat(restorer.runWithRestore(fiber)).isTrue();
    } finally {
      release.countDown();
      worker.shutdownNow();
      assertThat(worker.awaitTermination(10, SECONDS)).isTrue();
    }
  }
}
