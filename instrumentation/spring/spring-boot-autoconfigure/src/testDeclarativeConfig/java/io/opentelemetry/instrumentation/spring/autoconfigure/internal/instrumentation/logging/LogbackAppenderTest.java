/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure.internal.instrumentation.logging;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class LogbackAppenderTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Test
  void mdcAppender() {
    OpenTelemetryAppender.install(null);
    Map<String, Object> properties = new HashMap<>();
    properties.put("logging.config", "classpath:declarative-logback-test.xml");
    properties.put(
        "otel.distribution.spring_starter.instrumentation.disabled[0]", "logback_appender");
    properties.put("otel.instrumentation/development.java.logback_mdc.add_baggage", "true");
    properties.put("otel.instrumentation/development.java.common.logging.trace_id_key", "traceid");
    properties.put("otel.instrumentation/development.java.common.logging.span_id_key", "spanid");
    properties.put(
        "otel.instrumentation/development.java.common.logging.trace_flags_key", "traceflags");

    SpringApplication app =
        new SpringApplication(
            TestingOpenTelemetryConfiguration.class, OpenTelemetryAppenderAutoConfiguration.class);
    app.setWebApplicationType(WebApplicationType.NONE);
    app.setDefaultProperties(properties);
    try (ConfigurableApplicationContext context = app.run()) {
      assertThat(context.containsBean("logbackOtelAppenderInitializer")).isFalse();
      ListAppender<ILoggingEvent> listAppender = getListAppender();
      listAppender.list.clear();

      Span span = testing.getOpenTelemetry().getTracer("test").spanBuilder("test").startSpan();
      try (Scope ignored = Baggage.builder().put("key", "value").build().makeCurrent();
          Scope ignoredSpan = span.makeCurrent()) {
        LoggerFactory.getLogger("test").info("test log message");
      } finally {
        span.end();
      }

      assertThat(testing.logRecords()).isEmpty();
      assertThat(listAppender.list)
          .satisfiesExactly(event -> {
            assertThat(event.getMessage()).isEqualTo("test log message");
            assertThat(event.getMDCPropertyMap())
                .containsOnlyKeys("traceid", "spanid", "traceflags", "baggage.key");
          });
    }
  }

  @SuppressWarnings("unchecked")
  private static ListAppender<ILoggingEvent> getListAppender() {
    ch.qos.logback.classic.Logger rootLogger =
        (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender mdcAppender =
        (io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender)
            rootLogger.getAppender("OpenTelemetryMdc");
    return (ListAppender<ILoggingEvent>) mdcAppender.getAppender("List");
  }

  @Configuration(proxyBeanMethods = false)
  static class TestingOpenTelemetryConfiguration {

    @Bean
    OpenTelemetry openTelemetry() {
      return testing.getOpenTelemetry();
    }
  }
}
