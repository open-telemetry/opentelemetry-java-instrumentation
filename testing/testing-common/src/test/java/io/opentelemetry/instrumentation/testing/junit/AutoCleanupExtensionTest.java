/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.RegisterExtension;

class AutoCleanupExtensionTest {

  static final AtomicInteger count = new AtomicInteger(0);

  @RegisterExtension final AutoCleanupExtension autoCleanup = AutoCleanupExtension.create();

  @Test
  void shouldRunCleanupAfterTest() {
    autoCleanup.deferCleanup(count::incrementAndGet);

    assertThat(count.get()).isEqualTo(0);
  }

  @AfterAll
  static void verifyCount() {
    assertThat(count.get()).isEqualTo(1);
  }

  @Test
  void shouldRunCleanupAfterAll() throws Exception {
    AutoCleanupExtension cleanup = AutoCleanupExtension.create();
    AtomicInteger countAfterAll = new AtomicInteger(0);

    cleanup.deferAfterAll(countAfterAll::incrementAndGet);

    assertThat(countAfterAll.get()).isEqualTo(0);

    cleanup.afterAll(null);

    assertThat(countAfterAll.get()).isEqualTo(1);
  }

  @Test
  void shouldRunDeferCleanupInLifoOrder() throws Exception {
    AutoCleanupExtension cleanup = AutoCleanupExtension.create();
    List<Integer> order = new ArrayList<>();

    cleanup.deferCleanup(() -> order.add(1));
    cleanup.deferCleanup(() -> order.add(2));
    cleanup.deferCleanup(() -> order.add(3));

    cleanup.afterEach(null);

    assertThat(order).containsExactly(3, 2, 1);
  }

  @Test
  void shouldRunRemainingCleanupAfterFailure() {
    AutoCleanupExtension cleanup = AutoCleanupExtension.create();
    List<String> order = new ArrayList<>();
    IllegalStateException failure = new IllegalStateException("channel cleanup failure");

    cleanup.deferCleanup(() -> order.add("server"));
    cleanup.deferCleanup(() -> {
      order.add("channel");
      throw failure;
    });

    assertThatThrownBy(() -> cleanup.afterEach(null)).isSameAs(failure);
    assertThat(order).containsExactly("channel", "server");
  }

  @Test
  void shouldRunRemainingClassCleanupAfterMultipleFailures() {
    AutoCleanupExtension cleanup = AutoCleanupExtension.create();
    ExtensionContext testClass = mock(ExtensionContext.class);
    List<String> order = new ArrayList<>();
    IllegalStateException clientFailure = new IllegalStateException("client cleanup failure");
    IllegalStateException adminFailure = new IllegalStateException("admin cleanup failure");

    cleanup.beforeAll(testClass);
    cleanup.deferAfterAll(() -> order.add("container"));
    cleanup.deferAfterAll(() -> {
      order.add("client");
      throw clientFailure;
    });
    cleanup.deferAfterAll(() -> {
      order.add("admin");
      throw adminFailure;
    });

    assertThatThrownBy(() -> cleanup.afterAll(testClass))
        .isInstanceOf(AssertionError.class)
        .satisfies(t -> assertThat(t.getSuppressed()).containsExactly(adminFailure, clientFailure));
    assertThat(order).containsExactly("admin", "client", "container");
  }

  @Test
  void shouldRunCleanupForEachClassWithoutCleaningUpNestedClassesEarly() throws Exception {
    AutoCleanupExtension cleanup = AutoCleanupExtension.create();
    ExtensionContext firstClass = mock(ExtensionContext.class);
    ExtensionContext nestedClass = mock(ExtensionContext.class);
    ExtensionContext secondClass = mock(ExtensionContext.class);
    AtomicInteger countAfterAll = new AtomicInteger();

    cleanup.beforeAll(firstClass);
    cleanup.beforeAll(nestedClass);
    cleanup.deferAfterAll(countAfterAll::incrementAndGet);
    cleanup.afterAll(nestedClass);
    assertThat(countAfterAll.get()).isZero();
    cleanup.afterAll(firstClass);
    assertThat(countAfterAll.get()).isEqualTo(1);

    cleanup.beforeAll(secondClass);
    cleanup.deferAfterAll(countAfterAll::incrementAndGet);
    cleanup.afterAll(secondClass);
    assertThat(countAfterAll.get()).isEqualTo(2);
  }

  @Test
  void shouldRunCleanupForNextClassAfterCleanupFails() throws Exception {
    AutoCleanupExtension cleanup = AutoCleanupExtension.create();
    ExtensionContext firstClass = mock(ExtensionContext.class);
    ExtensionContext secondClass = mock(ExtensionContext.class);
    AtomicInteger countAfterAll = new AtomicInteger();

    cleanup.beforeAll(firstClass);
    cleanup.deferAfterAll(() -> {
      throw new IllegalStateException("cleanup failure");
    });
    assertThatThrownBy(() -> cleanup.afterAll(firstClass))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("cleanup failure");

    cleanup.beforeAll(secondClass);
    cleanup.deferAfterAll(countAfterAll::incrementAndGet);
    cleanup.afterAll(secondClass);
    assertThat(countAfterAll.get()).isEqualTo(1);
  }
}
