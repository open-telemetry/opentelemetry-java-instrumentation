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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.metrics.Meter;
import io.opentelemetry.api.metrics.ObservableLongGauge;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.jmx.internal.ExperimentalJmxMetricHandler;
import io.opentelemetry.instrumentation.jmx.internal.handler.HandlerRegistry;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.metrics.SdkMeterProvider;
import io.opentelemetry.sdk.metrics.data.MetricData;
import io.opentelemetry.sdk.testing.exporter.InMemoryMetricReader;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import javax.management.MBeanAttributeInfo;
import javax.management.MBeanInfo;
import javax.management.MBeanServerConnection;
import javax.management.ObjectName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class MetricRegistrarTest {

  private static final IncludeExclude ALL_METRICS = IncludeExclude.builder().build();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private final InMemoryMetricReader reader = InMemoryMetricReader.create();
  private final MBeanServerConnection connection = mock(MBeanServerConnection.class);
  private OpenTelemetry openTelemetry;
  private ObjectName objectName;

  @BeforeEach
  void setUp() throws Exception {
    SdkMeterProvider meterProvider = SdkMeterProvider.builder().registerMetricReader(reader).build();
    cleanup.deferCleanup(meterProvider);
    openTelemetry = OpenTelemetrySdk.builder().setMeterProvider(meterProvider).build();
    objectName = new ObjectName("test:type=Metrics");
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
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void closesExtractorsAndHandlers(boolean enrollAfterClose) throws Exception {
    try (MetricRegistrar registrar = newRegistrar()) {
      ExperimentalJmxMetricHandler handler = mock(ExperimentalJmxMetricHandler.class);
      AtomicInteger closeCount = new AtomicInteger();
      when(handler.create(any(), any()))
          .thenAnswer(
              invocation -> {
                Meter meter = invocation.getArgument(0);
                ObservableLongGauge gauge =
                    meter
                        .gaugeBuilder("test.handler")
                        .ofLongs()
                        .buildWithCallback(measurement -> measurement.record(1));
                return (AutoCloseable)
                    () -> {
                      gauge.close();
                      closeCount.incrementAndGet();
                    };
              });
      MetricHandlerHolder holder = new MetricHandlerHolder("test");
      holder.setHandler(handler);

      if (enrollAfterClose) {
        registrar.close();
      }
      registrar.enrollExtractor(
          connection,
          singleton(objectName),
          newExtractor(),
          new AttributeInfo(42L, null),
          false,
          null);
      registrar.enrollHandler(connection, singleton(objectName), holder, false, null);
      if (!enrollAfterClose) {
        assertThat(reader.collectAllMetrics())
            .extracting(MetricData::getName)
            .containsExactlyInAnyOrder("test.extractor", "test.handler");
      } else {
        assertThat(closeCount.get()).isEqualTo(1);
        assertThat(reader.collectAllMetrics()).isEmpty();
      }

      registrar.close();
      registrar.close();
      assertThat(closeCount.get()).isEqualTo(1);
      assertThat(reader.collectAllMetrics()).isEmpty();
    }
  }

  @Test
  void closesHandlerCreatedDuringShutdown() throws Exception {
    CompletableFuture<Void> release = new CompletableFuture<>();
    CountDownLatch created = new CountDownLatch(1);
    ExecutorService executor = Executors.newSingleThreadExecutor();
    try (MetricRegistrar registrar = newRegistrar()) {
      ExperimentalJmxMetricHandler handler = mock(ExperimentalJmxMetricHandler.class);
      when(handler.create(any(), any()))
          .thenAnswer(
              invocation -> {
                Meter meter = invocation.getArgument(0);
                ObservableLongGauge gauge =
                    meter
                        .gaugeBuilder("test.handler")
                        .ofLongs()
                        .buildWithCallback(measurement -> measurement.record(1));
                created.countDown();
                release.join();
                return gauge;
              });
      MetricHandlerHolder holder = new MetricHandlerHolder("test");
      holder.setHandler(handler);
      Future<?> enrollment =
          executor.submit(
              () -> registrar.enrollHandler(connection, singleton(objectName), holder, false, null));
      assertThat(created.await(10, SECONDS)).isTrue();
      assertThat(reader.collectAllMetrics())
          .extracting(MetricData::getName)
          .containsExactly("test.handler");

      registrar.close();
      release.complete(null);
      enrollment.get(10, SECONDS);
      assertThat(reader.collectAllMetrics()).isEmpty();
    } finally {
      release.complete(null);
      executor.shutdownNow();
      assertThat(executor.awaitTermination(10, SECONDS)).isTrue();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void closesRegistrationsAfterDiscoveryOutlivesShutdown(boolean interruptClose) throws Exception {
    CompletableFuture<Void> release = new CompletableFuture<>();
    CountDownLatch querying = new CountDownLatch(1);
    CountDownLatch handlerClosed = new CountDownLatch(1);
    when(connection.queryNames(objectName, null))
        .thenAnswer(
            invocation -> {
              querying.countDown();
              // Remote queries need not respond to interruption.
              release.join();
              return singleton(objectName);
            });
    ExperimentalJmxMetricHandler handler = mock(ExperimentalJmxMetricHandler.class);
    when(handler.create(any(), any()))
        .thenAnswer(
            invocation -> {
              Meter meter = invocation.getArgument(0);
              ObservableLongGauge gauge =
                  meter
                      .gaugeBuilder("test.handler")
                      .ofLongs()
                      .buildWithCallback(measurement -> measurement.record(1));
              return (AutoCloseable)
                  () -> {
                    gauge.close();
                    handlerClosed.countDown();
                  };
            });
    HandlerRegistry handlers = mock(HandlerRegistry.class);
    when(handlers.getHandler("test")).thenReturn(handler);
    MetricConfiguration configuration = new MetricConfiguration();
    configuration.addMetricDef(
        new MetricDef(
            BeanGroup.forBeans(singleton(objectName.toString())),
            singletonList(newExtractor()),
            singletonList(new MetricHandlerHolder("test"))));

    try (AutoCloseable collection =
        JmxMetricInsight.createService(openTelemetry, 1000)
            .start(
                configuration,
                () -> singletonList(connection),
                handlers,
                ALL_METRICS,
                ALL_METRICS)) {
      try {
        assertThat(querying.await(10, SECONDS)).isTrue();
        if (interruptClose) {
          Thread.currentThread().interrupt();
          try {
            assertThatThrownBy(collection::close).isInstanceOf(InterruptedException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
          } finally {
            Thread.interrupted();
          }
        } else {
          collection.close();
        }

        release.complete(null);
        assertThat(handlerClosed.await(10, SECONDS)).isTrue();
        verify(connection).getMBeanInfo(objectName);
        assertThat(reader.collectAllMetrics()).isEmpty();
      } finally {
        release.complete(null);
      }
    }
  }

  private MetricRegistrar newRegistrar() {
    return new MetricRegistrar(openTelemetry, "test", "test", ALL_METRICS, ALL_METRICS);
  }

  private static MetricExtractor newExtractor() {
    return new MetricExtractor(
        BeanAttributeExtractor.fromName("Value"),
        new MetricInfo("test.extractor", null, null, "1", MetricInfo.Type.GAUGE),
        emptyList());
  }
}
