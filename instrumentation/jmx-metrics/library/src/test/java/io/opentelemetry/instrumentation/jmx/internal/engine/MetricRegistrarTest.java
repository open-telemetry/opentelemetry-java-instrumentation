/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jmx.internal.engine;

import static java.util.Collections.emptyList;
import static java.util.Collections.singleton;
import static java.util.Collections.singletonList;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.api.metrics.ObservableLongGauge;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.jmx.internal.ExperimentalJmxMetricHandler;
import io.opentelemetry.instrumentation.jmx.internal.handler.HandlerRegistry;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import java.util.concurrent.CompletableFuture;
import javax.management.MBeanAttributeInfo;
import javax.management.MBeanInfo;
import javax.management.MBeanServerConnection;
import javax.management.ObjectName;
import org.junit.jupiter.api.Test;

class MetricRegistrarTest {

  private static final IncludeExclude ALL_METRICS = IncludeExclude.builder().build();

  @Test
  void closesInProgressRegistrationWhenShutdownIsInterrupted() throws Exception {
    InMemoryMetricReader reader = InMemoryMetricReader.create();
    ObjectName objectName = new ObjectName("test:type=Metrics");
    MBeanServerConnection connection = mock(MBeanServerConnection.class);
    when(connection.getAttribute(objectName, "Value")).thenReturn(42L);
    when(connection.getMBeanInfo(objectName))
        .thenReturn(
            new MBeanInfo(
                "Metrics",
                "Test metrics",
                new MBeanAttributeInfo[] {
                  new MBeanAttributeInfo("Value", "long", "Test value", true, false, false)
                },
                null,
                null,
                null));
    when(connection.queryNames(objectName, null)).thenReturn(singleton(objectName));
    CompletableFuture<Thread> discoveryThread = new CompletableFuture<>();
    CompletableFuture<Void> releaseDiscovery = new CompletableFuture<>();
    ExperimentalJmxMetricHandler handler = mock(ExperimentalJmxMetricHandler.class);
    when(handler.create(any(), any()))
        .thenAnswer(invocation -> {
          Meter meter = invocation.getArgument(0);
          ObservableLongGauge gauge =
              meter
                  .gaugeBuilder("test.handler")
                  .ofLongs()
                  .buildWithCallback(measurement -> measurement.record(1));
          discoveryThread.complete(Thread.currentThread());
          // Hold the handle back after the SDK has registered the callback.
          releaseDiscovery.join();
          return gauge;
        });
    HandlerRegistry handlers = mock(HandlerRegistry.class);
    when(handlers.getHandler("test")).thenReturn(handler);
    MetricConfiguration configuration = new MetricConfiguration();
    configuration.addMetricDef(
        new MetricDef(
            BeanGroup.forBeans(singleton(objectName.toString())),
            singletonList(
                new MetricExtractor(
                    BeanAttributeExtractor.fromName("Value"),
                    new MetricInfo("test.extractor", null, null, "1", MetricInfo.Type.GAUGE),
                    emptyList())),
            singletonList(new MetricHandlerHolder("test"))));

    try (SdkMeterProvider meterProvider =
            SdkMeterProvider.builder().registerMetricReader(reader).build();
        AutoCloseable collection =
            JmxMetricInsight.createService(
                    OpenTelemetrySdk.builder().setMeterProvider(meterProvider).build(), 1000)
                .start(
                    configuration,
                    () -> singletonList(connection),
                    handlers,
                    ALL_METRICS,
                    ALL_METRICS)) {
      try {
        Thread discovery = discoveryThread.get(10, SECONDS);
        assertThat(reader.collectAllMetrics())
            .extracting(MetricData::getName)
            .containsExactlyInAnyOrder("test.extractor", "test.handler");

        Thread.currentThread().interrupt();
        try {
          assertThatThrownBy(collection::close).isInstanceOf(InterruptedException.class);
          assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
          Thread.interrupted();
        }

        releaseDiscovery.complete(null);
        discovery.join(SECONDS.toMillis(10));
        assertThat(discovery.isAlive()).isFalse();
        assertThat(reader.collectAllMetrics()).isEmpty();
      } finally {
        releaseDiscovery.complete(null);
      }
    }
  }
}
