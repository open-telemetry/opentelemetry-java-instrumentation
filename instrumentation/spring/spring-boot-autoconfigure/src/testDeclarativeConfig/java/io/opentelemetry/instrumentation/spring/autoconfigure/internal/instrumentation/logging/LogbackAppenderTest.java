/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure.internal.instrumentation.logging;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static java.util.Collections.singletonMap;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.util.HashMap;
import java.util.Map;
import net.logstash.logback.argument.StructuredArguments;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class LogbackAppenderTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @AfterEach
  void resetAppender() {
    OpenTelemetryAppender.install(null);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void appliesDeclarativeSelectorsAtStartup(boolean appenderDeclaredInXml) {
    SpringApplication app = newApplication();
    app.setAdditionalProfiles("logback");
    if (appenderDeclaredInXml) {
      app.setDefaultProperties(
          singletonMap("logging.config", "classpath:logback-otel-appenders.xml"));
    }
    try (ConfigurableApplicationContext ignored = app.run()) {
      testing.clearData();
      MDC.put("request-id", "123");
      MDC.put("user-1", "alice");
      MDC.put("user-name", "ignored");
      MDC.put("request-secret", "hidden");
      MDC.put("legacy-key", "ignored");
      try {
        LoggerFactory.getLogger("test")
            .info(
                "test log message: {}",
                "arg",
                StructuredArguments.keyValue("structured-key", "value"),
                StructuredArguments.keyValue("structured-secret", "hidden"),
                StructuredArguments.keyValue("other", "ignored"));
      } finally {
        MDC.clear();
      }

      testing.waitAndAssertLogRecords(log ->
          log.hasBody("test log message: arg")
              .hasAttributesSatisfyingExactly(
                  equalTo(stringKey("request-id"), "123"),
                  equalTo(stringKey("user-1"), "alice"),
                  equalTo(stringKey("structured-key"), "value"),
                  equalTo(stringKey("log.body.template"), "test log message: {}")));
    }
  }

  @Test
  void deprecatedDeclarativeMdcListSelectsKeysLiterally() {
    String property =
        "otel.instrumentation/development.java.logback_appender.capture_mdc_attributes/development";
    Map<String, Object> properties = new HashMap<>();
    properties.put(property + "[0]", "*");
    properties.put(property + "[1]", "key1");
    SpringApplication app = newApplication();
    app.setDefaultProperties(properties);
    try (ConfigurableApplicationContext ignored = app.run()) {
      testing.clearData();
      MDC.put("key1", "val1");
      MDC.put("key2", "val2");
      try {
        LoggerFactory.getLogger("test").info("legacy MDC selector");
      } finally {
        MDC.clear();
      }

      testing.waitAndAssertLogRecords(log ->
          log.hasBody("legacy MDC selector")
              .hasAttributesSatisfyingExactly(equalTo(stringKey("key1"), "val1")));
    }
  }

  @Test
  void mdcAppender() {
    Map<String, Object> properties = new HashMap<>();
    properties.put("logging.config", "classpath:logback-otel-appenders.xml");
    properties.put(
        "otel.distribution.spring_starter.instrumentation.disabled[0]", "logback_appender");
    properties.put("otel.instrumentation/development.java.logback_mdc.add_baggage", "true");
    properties.put("otel.instrumentation/development.java.common.logging.trace_id_key", "traceid");
    properties.put("otel.instrumentation/development.java.common.logging.span_id_key", "spanid");
    properties.put(
        "otel.instrumentation/development.java.common.logging.trace_flags_key", "traceflags");

    SpringApplication app = newApplication();
    app.setDefaultProperties(properties);
    try (ConfigurableApplicationContext ignoredContext = app.run()) {
      ListAppender<ILoggingEvent> listAppender = getListAppender();
      listAppender.list.clear();
      testing.clearData();

      try (Scope ignored = Baggage.builder().put("key", "value").build().makeCurrent()) {
        testing.runWithSpan(
            "test",
            () -> {
              LoggerFactory.getLogger("test").info("test log message");

              // Assert before ending the span, which the test SDK itself logs.
              assertThat(testing.logRecords()).isEmpty();
              assertThat(listAppender.list)
                  .satisfiesExactly(event -> {
                    assertThat(event.getMessage()).isEqualTo("test log message");
                    assertThat(event.getMDCPropertyMap())
                        .containsOnlyKeys("traceid", "spanid", "traceflags", "baggage.key");
                  });
            });
      }
    }
  }

  private static SpringApplication newApplication() {
    SpringApplication app =
        new SpringApplication(
            TestingOpenTelemetryConfiguration.class, OpenTelemetryAppenderAutoConfiguration.class);
    app.setWebApplicationType(WebApplicationType.NONE);
    return app;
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
