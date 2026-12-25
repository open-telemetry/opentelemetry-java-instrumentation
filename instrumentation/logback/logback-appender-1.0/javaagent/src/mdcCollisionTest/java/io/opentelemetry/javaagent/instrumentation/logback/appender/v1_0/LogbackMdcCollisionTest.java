/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.spi.LoggingEventVO;
import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.read.ListAppender;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

class LogbackMdcCollisionTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void exportsOriginalMdcFromPreDispatchSnapshot() {
    Logger logger = (Logger) LoggerFactory.getLogger("mdc-snapshot");
    logger.setLevel(Level.INFO);
    logger.setAdditive(false);
    ListAppender<ILoggingEvent> applicationAppender = new ListAppender<>();
    applicationAppender.start();
    logger.addAppender(applicationAppender);
    try {
      MDC.put("service.name", "application-service");
      ILoggingEvent event =
          new LoggingEvent(getClass().getName(), logger, Level.INFO, "snapshot", null, null);
      ILoggingEvent snapshot = LoggingEventVO.build(event);
      logger.callAppenders(snapshot);

      boolean resourceEnabled =
          "service.name"
              .equals(System.getProperty("otel.instrumentation.common.mdc.resource-attributes"));
      assertThat(applicationAppender.list)
          .singleElement()
          .satisfies(logged ->
              assertThat(logged.getMDCPropertyMap())
                  .containsEntry(
                      "service.name",
                      resourceEnabled ? "mdc-collision-test" : "application-service"));
      testing.waitAndAssertLogRecords(record -> {
        record.hasBody("snapshot");
        record.hasAttributes(Attributes.of(stringKey("service.name"), "application-service"));
      });
    } finally {
      logger.detachAppender(applicationAppender);
      applicationAppender.stop();
      MDC.clear();
    }
  }

  @ParameterizedTest
  @CsvSource({"false, false", "false, true", "true, false", "true, true"})
  void exportsOriginalMdcValuesEvenWhenEventMdcIsEnriched(boolean async, boolean existingTraceId)
      throws Exception {
    Logger logger = (Logger) LoggerFactory.getLogger("mdc-collision");
    LoggerContext loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
    logger.setLevel(Level.INFO);
    logger.setAdditive(false);
    CountDownLatch producerFinished = new CountDownLatch(1);
    CountDownLatch delivered = new CountDownLatch(1);
    AtomicReference<Map<String, String>> output = new AtomicReference<>();
    AppenderBase<ILoggingEvent> applicationAppender =
        new AppenderBase<ILoggingEvent>() {
          @Override
          protected void append(ILoggingEvent event) {
            if (async) {
              try {
                producerFinished.await();
              } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                return;
              }
            }
            output.set(new HashMap<>(event.getMDCPropertyMap()));
            delivered.countDown();
          }
        };
    applicationAppender.setContext(loggerContext);
    applicationAppender.start();
    AsyncAppender asyncAppender = new AsyncAppender();
    asyncAppender.setContext(loggerContext);
    asyncAppender.setName("collision-async");
    if (async) {
      asyncAppender.addAppender(applicationAppender);
      asyncAppender.start();
      logger.addAppender(asyncAppender);
    } else {
      logger.addAppender(applicationAppender);
    }

    try {
      MDC.put("service.name", "application-service");
      MDC.put("baggage.foo", "application-baggage");
      if (existingTraceId) {
        MDC.put("trace_id", "application-trace");
      }
      Runnable log =
          () -> {
            try (Scope ignored =
                Baggage.builder().put("foo", "agent-baggage").build().makeCurrent()) {
              logger.info("collision message");
              assertThat(MDC.get("service.name")).isEqualTo("application-service");
              assertThat(MDC.get("baggage.foo")).isEqualTo("application-baggage");
              if (existingTraceId) {
                assertThat(MDC.get("trace_id")).isEqualTo("application-trace");
              }
            }
          };
      if (existingTraceId) {
        testing.runWithSpan("parent", log::run);
      } else {
        log.run();
      }
      if (async) {
        MDC.put("service.name", "after-log");
        MDC.put("baggage.foo", "after-log");
      }
      producerFinished.countDown();

      assertThat(delivered.await(10, SECONDS)).isTrue();
      boolean baggageEnabled = Boolean.getBoolean("otel.instrumentation.logback-mdc.add-baggage");
      boolean resourceEnabled =
          "service.name"
              .equals(System.getProperty("otel.instrumentation.common.mdc.resource-attributes"));
      assertThat(output.get())
          .containsEntry(
              "service.name", resourceEnabled ? "mdc-collision-test" : "application-service")
          .containsEntry("baggage.foo", baggageEnabled ? "agent-baggage" : "application-baggage")
          .doesNotContainKeys("span_id", "trace_flags");
      if (existingTraceId) {
        assertThat(output.get()).containsEntry("trace_id", "application-trace");
      } else {
        assertThat(output.get()).doesNotContainKey("trace_id");
      }

      AttributesBuilder expectedBuilder =
          Attributes.builder()
              .put(stringKey("service.name"), "application-service")
              .put(stringKey("baggage.foo"), "application-baggage");
      if (existingTraceId) {
        expectedBuilder.put(stringKey("trace_id"), "application-trace");
      }
      Attributes expected = expectedBuilder.build();
      testing.waitAndAssertLogRecords(record -> {
        record.hasBody("collision message");
        record.hasAttributes(expected);
      });
    } finally {
      producerFinished.countDown();
      logger.detachAppender(async ? asyncAppender : applicationAppender);
      asyncAppender.stop();
      applicationAppender.stop();
      MDC.clear();
    }
  }
}
