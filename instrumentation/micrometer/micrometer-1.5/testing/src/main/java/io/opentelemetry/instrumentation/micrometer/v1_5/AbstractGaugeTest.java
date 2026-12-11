/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.micrometer.v1_5.AbstractCounterTest.INSTRUMENTATION_NAME;
import static io.opentelemetry.instrumentation.test.utils.GcUtils.awaitGc;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static java.util.concurrent.TimeUnit.MILLISECONDS;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.TimeGauge;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.lang.ref.WeakReference;
import java.net.URL;
import java.net.URLClassLoader;
import java.time.Duration;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import org.assertj.core.api.AbstractIterableAssert;
import org.junit.jupiter.api.Test;

public abstract class AbstractGaugeTest {

  protected abstract InstrumentationExtension testing();

  @Test
  void testGauge() {
    // given
    Gauge gauge =
        Gauge.builder("testGauge", () -> 42)
            .description("This is a test gauge")
            .tags("tag", "value")
            .baseUnit("items")
            .register(Metrics.globalRegistry);

    // then
    testing()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("testGauge")
                    .hasDescription("This is a test gauge")
                    .hasUnit("items")
                    .hasDoubleGaugePointsSatisfying(point ->
                        point
                            .hasValue(42)
                            .hasAttributesSatisfyingExactly(equalTo(stringKey("tag"), "value"))));

    // when
    Metrics.globalRegistry.remove(gauge);
    testing().clearData();

    // then
    testing()
        .waitAndAssertMetrics(INSTRUMENTATION_NAME, "testGauge", AbstractIterableAssert::isEmpty);
  }

  @Test
  void removeTimeGaugeUnregistersCallback() {
    AtomicLong value = new AtomicLong(42);
    TimeGauge gauge =
        TimeGauge.builder("test.time.remove", value, MILLISECONDS, AtomicLong::doubleValue)
            .register(Metrics.globalRegistry);

    testing()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("test.time.remove")
                    .hasUnit("seconds")
                    .hasDoubleGaugePointsSatisfying(point -> point.hasValue(0.042)));

    testing().clearData();
    Metrics.globalRegistry.remove(gauge);
    assertThat(testing().metrics())
        .noneMatch(metric ->
            metric.getInstrumentationScopeInfo().getName().equals(INSTRUMENTATION_NAME)
                && metric.getName().equals("test.time.remove"));
  }

  @Test
  void testGaugeDependingOnThreadContextClassLoader() {
    // given
    ClassLoader dummy = new URLClassLoader(new URL[0]);
    ClassLoader prior = Thread.currentThread().getContextClassLoader();
    Gauge gauge;
    try {
      Thread.currentThread().setContextClassLoader(dummy);
      gauge =
          Gauge.builder(
                  "testGauge",
                  () -> {
                    // will throw an exception before value is reported if assertion fails
                    // then we assert below that value was reported
                    assertThat(Thread.currentThread().getContextClassLoader()).isEqualTo(dummy);
                    return 42;
                  })
              .description("This is a test gauge")
              .tags("tag", "value")
              .baseUnit("items")
              .register(Metrics.globalRegistry);
    } finally {
      Thread.currentThread().setContextClassLoader(prior);
    }

    // then
    testing()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("testGauge")
                    .hasDescription("This is a test gauge")
                    .hasUnit("items")
                    .hasDoubleGaugePointsSatisfying(point ->
                        point
                            .hasValue(42)
                            .hasAttributesSatisfyingExactly(equalTo(stringKey("tag"), "value"))));

    // when
    Metrics.globalRegistry.remove(gauge);
    testing().clearData();

    // then
    testing()
        .waitAndAssertMetrics(INSTRUMENTATION_NAME, "testGauge", AbstractIterableAssert::isEmpty);
  }

  @Test
  void gaugesWithSameNameAndDifferentTags() {
    // given
    Gauge.builder("testGaugeWithTags", () -> 12)
        .description("First description wins")
        .baseUnit("items")
        .tags("tag", "1")
        .register(Metrics.globalRegistry);
    Gauge.builder("testGaugeWithTags", () -> 42)
        .description("ignored")
        .baseUnit("items")
        .tags("tag", "2")
        .register(Metrics.globalRegistry);

    // then
    testing()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("testGaugeWithTags")
                    .hasDescription("First description wins")
                    .hasUnit("items")
                    .hasDoubleGaugePointsSatisfying(
                        point ->
                            point
                                .hasValue(12)
                                .hasAttributesSatisfyingExactly(equalTo(stringKey("tag"), "1")),
                        point ->
                            point
                                .hasValue(42)
                                .hasAttributesSatisfyingExactly(equalTo(stringKey("tag"), "2"))));
  }

  @Test
  void testWeakRefGauge() throws InterruptedException, TimeoutException {
    // given
    AtomicLong num = new AtomicLong(42);
    Gauge.builder("testWeakRefGauge", num, AtomicLong::get)
        .strongReference(false)
        .register(Metrics.globalRegistry);

    // then
    testing()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("testWeakRefGauge")
                    .hasDoubleGaugePointsSatisfying(point -> point.hasValue(42)));

    // when
    WeakReference<AtomicLong> numWeakRef = new WeakReference<>(num);
    num = null;
    awaitGc(numWeakRef, Duration.ofSeconds(10));
    testing().clearData();

    // then
    testing()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME, "testWeakRefGauge", AbstractIterableAssert::isEmpty);
  }
}
