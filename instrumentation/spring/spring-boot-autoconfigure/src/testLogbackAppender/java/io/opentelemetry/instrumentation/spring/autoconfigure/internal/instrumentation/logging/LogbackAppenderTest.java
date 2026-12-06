/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure.internal.instrumentation.logging;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.spi.AppenderAttachable;
import ch.qos.logback.core.spi.FilterReply;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import io.opentelemetry.instrumentation.spring.autoconfigure.internal.properties.EarlyInstrumentationConfig;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.logs.data.LogRecordData;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.logstash.logback.argument.StructuredArguments;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.ILoggerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

class LogbackAppenderTest {

  private static final Class<?> openTelemetryAppenderClass =
      io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender.class;
  private static final Class<?> openTelemetryMdcAppenderClass =
      io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender.class;

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @BeforeEach
  void setUp() {
    // reset the appender
    OpenTelemetryAppender.install(null);
  }

  @Configuration
  static class TestingOpenTelemetryConfiguration {

    @Bean
    OpenTelemetry openTelemetry() {
      return testing.getOpenTelemetry();
    }
  }

  @Test
  void absentStructuredSelectorDefersToAppenderConfiguration() {
    Map<String, Object> properties = new HashMap<>();

    assertThat(structuredAttributes(properties).structuredAttributes).isNull();
  }

  @Test
  void emptyStructuredSelectorDefersToAppenderConfiguration() {
    Map<String, Object> properties = new HashMap<>();
    properties.put("otel.instrumentation.common.logging.structured-attributes.included", "");
    properties.put("otel.instrumentation.common.logging.structured-attributes.excluded", "");

    assertThat(structuredAttributes(properties).structuredAttributes).isNull();
  }

  @Test
  void structuredSelectorAppliesToAllAppenderSources() {
    Map<String, Object> properties = new HashMap<>();
    properties.put("otel.file_format", "1.1");
    properties.put(
        "otel.instrumentation/development.java.common.logging.structured_attributes.included[0]",
        "key*");
    properties.put(
        "otel.instrumentation/development.java.common.logging.structured_attributes.excluded[0]",
        "key2");

    assertStructuredSelector(
        structuredAttributes(properties),
        selector -> {
          assertThat(selector.matches("key1")).isTrue();
          assertThat(selector.matches("key2")).isFalse();
          assertThat(selector.matches("other")).isFalse();
        });
  }

  @Test
  void structuredSelectorCanExcludeAllSources() {
    Map<String, Object> properties = new HashMap<>();
    properties.put("otel.instrumentation.common.logging.structured-attributes.excluded", "*");

    assertStructuredSelector(
        structuredAttributes(properties),
        selector -> {
          assertThat(selector.matches("key1")).isFalse();
          assertThat(selector.matches("key2")).isFalse();
        });
  }

  @ParameterizedTest
  @CsvSource({
    "logback-test-no-mdc.xml, false",
    "logback-no-otel-appenders.xml, false",
    "logback-test-no-mdc.xml, true",
    "logback-no-otel-appenders.xml, true"
  })
  void shouldApplyStructuredSelectorToEmittedLogs(
      String configurationFile, boolean declarativeConfig) {
    Map<String, Object> properties = new HashMap<>();
    properties.put("logging.config", "classpath:" + configurationFile);
    if (declarativeConfig) {
      properties.put("otel.file_format", "1.1");
      properties.put(
          "otel.instrumentation/development.java.common.logging.structured_attributes.included[0]",
          "key*");
      properties.put(
          "otel.instrumentation/development.java.common.logging.structured_attributes.excluded[0]",
          "key2");
      properties.put(
          "otel.instrumentation/development.java.logback_appender.capture_code_attributes/development",
          false);
    } else {
      properties.put("otel.instrumentation.common.logging.structured-attributes.included", "key*");
      properties.put("otel.instrumentation.common.logging.structured-attributes.excluded", "key2");
      properties.put(
          "otel.instrumentation.logback-appender.experimental.capture-code-attributes", false);
    }

    SpringApplication app =
        new SpringApplication(
            TestingOpenTelemetryConfiguration.class, OpenTelemetryAppenderAutoConfiguration.class);
    app.setDefaultProperties(properties);
    ConfigurableApplicationContext context = app.run();
    cleanup.deferCleanup(context);
    testing.clearData();

    assertThat(countAppenders(openTelemetryAppenderClass)).isEqualTo(1);

    LoggerFactory.getLogger("test")
        .info(
            "structured log message",
            StructuredArguments.keyValue("key1", "val1"),
            StructuredArguments.keyValue("key2", "val2"),
            StructuredArguments.keyValue("other", "val3"));

    testing.waitAndAssertLogRecords(logRecord ->
        logRecord
            .hasBody("structured log message")
            .hasAttributesSatisfyingExactly(equalTo(stringKey("key1"), "val1")));
  }

  private static CapturingOpenTelemetryAppender structuredAttributes(
      Map<String, Object> properties) {
    CapturingOpenTelemetryAppender appender = new CapturingOpenTelemetryAppender();
    LogbackAppenderInstaller.initializeStructuredAttributesFromProperties(
        javaConfig(properties).get("common").get("logging"), appender);
    return appender;
  }

  private static DeclarativeConfigProperties javaConfig(Map<String, Object> properties) {
    StandardEnvironment environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new MapPropertySource("test", properties));
    return EarlyInstrumentationConfig.create(environment).get("java");
  }

  private static void assertStructuredSelector(
      CapturingOpenTelemetryAppender appender, Consumer<IncludeExclude> assertion) {
    IncludeExclude selector = requireNonNull(appender.structuredAttributes);
    assertion.accept(selector);
  }

  private static final class CapturingOpenTelemetryAppender extends OpenTelemetryAppender {
    private IncludeExclude structuredAttributes;
    private IncludeExclude mdcAttributes;
    private String mdcAttributesIncluded;
    private IncludeExclude loggerContextAttributes;
    private String loggerContextAttributesIncluded;

    @Override
    public void setStructuredAttributes(IncludeExclude structuredAttributes) {
      this.structuredAttributes = structuredAttributes;
    }

    @Override
    public void setMdcAttributes(IncludeExclude mdcAttributes) {
      this.mdcAttributes = mdcAttributes;
    }

    @Override
    public void setMdcAttributesIncluded(String mdcAttributesIncluded) {
      this.mdcAttributesIncluded = mdcAttributesIncluded;
    }

    @Override
    public void setLoggerContextAttributes(IncludeExclude loggerContextAttributes) {
      this.loggerContextAttributes = loggerContextAttributes;
    }

    @Override
    public void setLoggerContextAttributesIncluded(String loggerContextAttributesIncluded) {
      this.loggerContextAttributesIncluded = loggerContextAttributesIncluded;
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void selectorSettingsPreserveXmlWhenUnset(boolean declarativeConfig) {
    Map<String, Object> properties = new HashMap<>();
    if (declarativeConfig) {
      properties.put("otel.file_format", "1.1");
    }
    CapturingOpenTelemetryAppender appender = new CapturingOpenTelemetryAppender();
    appender.setMdcAttributesIncluded("*");
    appender.setLoggerContextAttributesIncluded("*");

    DeclarativeConfigProperties config = javaConfig(properties).get("logback_appender");
    LogbackAppenderInstaller.initializeMdcAttributesFromProperties(config, appender);
    LogbackAppenderInstaller.initializeLoggerContextAttributesFromProperties(config, appender);

    assertThat(appender.mdcAttributesIncluded).isEqualTo("*");
    assertThat(appender.mdcAttributes).isNull();
    assertThat(appender.loggerContextAttributesIncluded).isEqualTo("*");
    assertThat(appender.loggerContextAttributes).isNull();
  }

  @Test
  void appenderIsInstalledWithoutInstrumentationProperties() {
    Map<String, Object> properties = new HashMap<>();
    properties.put("logging.config", "classpath:logback-no-otel-appenders.xml");

    SpringApplication app =
        new SpringApplication(
            TestingOpenTelemetryConfiguration.class, OpenTelemetryAppenderAutoConfiguration.class);
    app.setDefaultProperties(properties);
    ConfigurableApplicationContext context = app.run();
    cleanup.deferCleanup(context);

    assertThat(countAppenders(openTelemetryAppenderClass)).isEqualTo(1);
  }

  @ParameterizedTest
  @CsvSource({
    "logback-test.xml, false",
    "logback-test-no-mdc.xml, false",
    "logback-test.xml, true",
    "logback-test-no-mdc.xml, true"
  })
  void shouldInitializeAppender(String configurationFile, boolean declarativeConfig) {
    Map<String, Object> properties = new HashMap<>();
    properties.put("logging.config", "classpath:" + configurationFile);
    if (declarativeConfig) {
      properties.put("otel.file_format", "1.1");
      properties.put(
          "otel.instrumentation/development.java.logback_appender.mdc_attributes/development.included",
          "key*");
      properties.put(
          "otel.instrumentation/development.java.logback_appender.mdc_attributes/development.excluded",
          "key2");
      properties.put(
          "otel.instrumentation/development.java.logback_appender.capture_code_attributes/development",
          false);
      properties.put(
          "otel.instrumentation/development.java.logback_appender.capture_template/development",
          "on");
      properties.put(
          "otel.instrumentation/development.java.logback_appender.logger_context_attributes/development.included[0]",
          "logger-context-key");
      // Declarative mode ignores flat properties, even when the corresponding setting is unset.
      properties.put("otel.instrumentation.logback-appender.experimental.capture-arguments", true);
    } else {
      properties.put(
          "otel.instrumentation.logback-appender.experimental.mdc-attributes.included", "key*");
      properties.put(
          "otel.instrumentation.logback-appender.experimental.mdc-attributes.excluded", "key2");
      properties.put(
          "otel.instrumentation.logback-appender.experimental.capture-code-attributes", false);
      properties.put("otel.instrumentation.logback-appender.experimental.capture-template", "on");
      properties.put(
          "otel.instrumentation.logback-appender.experimental.logger-context-attributes.included",
          "logger-context-key");
    }

    SpringApplication app =
        new SpringApplication(
            TestingOpenTelemetryConfiguration.class, OpenTelemetryAppenderAutoConfiguration.class);
    app.setDefaultProperties(properties);
    ConfigurableApplicationContext context = app.run();
    cleanup.deferCleanup(context);

    assertThat(countAppenders(openTelemetryAppenderClass)).isEqualTo(1);
    assertThat(countAppenders(openTelemetryMdcAppenderClass)).isEqualTo(1);

    ListAppender<ILoggingEvent> listAppender = getListAppender();
    listAppender.list.clear();

    MDC.put("key1", "val1");
    MDC.put("key2", "val2");
    ch.qos.logback.classic.Logger logger =
        (ch.qos.logback.classic.Logger) LoggerFactory.getLogger("test");
    LoggerContext loggerContext = logger.getLoggerContext();
    loggerContext.putProperty("logger-context-key", "context-value");
    try {
      logger.info("test log message: {}", "arg");
    } finally {
      MDC.clear();
      loggerContext.putProperty("logger-context-key", null);
    }

    List<LogRecordData> logRecords = testing.logRecords();
    assertThat(logRecords)
        .satisfiesOnlyOnce(
            // OTel appender automatically added or from an XML file, it should not
            // be added a second time by LogbackAppenderApplicationListener
            logRecord -> {
              assertThat(logRecord.getInstrumentationScopeInfo().getName()).isEqualTo("test");
              assertThat(logRecord.getBodyValue().asString()).contains("test log message: arg");

              Attributes attributes = logRecord.getAttributes();
              // key1, the code attributes should not be present because they are enabled
              // in the logback.xml file but are disabled with a property
              assertThat(attributes.asMap())
                  .hasSize(3)
                  .containsEntry(stringKey("key1"), "val1")
                  .containsEntry(stringKey("logger-context-key"), "context-value")
                  .containsEntry(stringKey("log.body.template"), "test log message: {}");
            });

    assertThat(listAppender.list)
        .satisfiesExactly(event ->
            assertThat(event)
                .satisfies(
                    e -> assertThat(e.getMessage()).isEqualTo("test log message: {}"),
                    e -> assertThat(e.getMDCPropertyMap()).containsOnlyKeys("key1", "key2")));
  }

  @Test
  void excludedOnlyMdcPropertySelectsEveryOtherKey() {
    Map<String, Object> properties = new HashMap<>();
    properties.put("logging.config", "classpath:logback-test-no-mdc.xml");
    properties.put(
        "otel.instrumentation.logback-appender.experimental.mdc-attributes.excluded", "key2");
    properties.put(
        "otel.instrumentation.logback-appender.experimental.capture-code-attributes", false);

    SpringApplication app =
        new SpringApplication(
            TestingOpenTelemetryConfiguration.class, OpenTelemetryAppenderAutoConfiguration.class);
    app.setDefaultProperties(properties);
    ConfigurableApplicationContext context = app.run();
    cleanup.deferCleanup(context);
    testing.clearData();

    MDC.put("key1", "val1");
    MDC.put("key2", "val2");
    try {
      LoggerFactory.getLogger("test").info("excluded MDC property");
    } finally {
      MDC.clear();
    }

    assertThat(testing.logRecords())
        .satisfiesOnlyOnce(logRecord ->
            assertThat(logRecord.getAttributes().asMap())
                .containsExactly(entry(stringKey("key1"), "val1")));
  }

  @Test
  void declarativeYamlSequenceMdcSelector() {
    Map<String, Object> properties = new HashMap<>();
    properties.put("logging.config", "classpath:logback-test-no-mdc.xml");
    properties.put("otel.file_format", "1.1");
    // a YAML sequence is flattened by the Spring environment into indexed properties
    properties.put(
        "otel.instrumentation/development.java.logback_appender.mdc_attributes/development.included[0]",
        "request-*");
    properties.put(
        "otel.instrumentation/development.java.logback_appender.mdc_attributes/development.included[1]",
        "user-?");
    properties.put(
        "otel.instrumentation/development.java.logback_appender.mdc_attributes/development.excluded[0]",
        "*-secret");
    properties.put(
        "otel.instrumentation/development.java.logback_appender.capture_code_attributes/development",
        false);

    SpringApplication app =
        new SpringApplication(
            TestingOpenTelemetryConfiguration.class, OpenTelemetryAppenderAutoConfiguration.class);
    app.setDefaultProperties(properties);
    ConfigurableApplicationContext context = app.run();
    cleanup.deferCleanup(context);
    testing.clearData();

    MDC.put("request-id", "123");
    MDC.put("user-1", "alice");
    MDC.put("user-name", "ignored");
    MDC.put("request-secret", "shh");
    try {
      LoggerFactory.getLogger("test").info("declarative MDC selector");
    } finally {
      MDC.clear();
    }

    assertThat(testing.logRecords())
        .satisfiesOnlyOnce(logRecord ->
            assertThat(logRecord.getAttributes().asMap())
                .containsOnly(
                    entry(stringKey("request-id"), "123"), entry(stringKey("user-1"), "alice")));
  }

  @ParameterizedTest
  @CsvSource({"false, false", "false, true", "true, true"})
  void mdcAppender(boolean declarativeConfig, boolean replacementConfigured) {
    Map<String, Object> properties = new HashMap<>();
    properties.put("logging.config", "classpath:logback-test.xml");
    if (declarativeConfig) {
      properties.put("otel.file_format", "1.1");
      properties.put(
          "otel.distribution.spring_starter.instrumentation.disabled[0]", "logback_appender");
      properties.put("otel.instrumentation/development.java.logback_mdc.add_baggage", "true");
      if (replacementConfigured) {
        properties.put(
            "otel.instrumentation/development.java.common.logging.trace_id_key", "traceid");
        properties.put(
            "otel.instrumentation/development.java.common.logging.span_id_key", "spanid");
        properties.put(
            "otel.instrumentation/development.java.common.logging.trace_flags_key", "traceflags");
      }
    } else {
      properties.put("otel.instrumentation.logback-appender.enabled", "false");
      properties.put("otel.instrumentation.logback-mdc.add-baggage", "true");
      if (replacementConfigured) {
        properties.put("otel.instrumentation.common.logging.trace-id-key", "traceid");
        properties.put("otel.instrumentation.common.logging.span-id-key", "spanid");
        properties.put("otel.instrumentation.common.logging.trace-flags-key", "traceflags");
      }
    }

    SpringApplication app =
        new SpringApplication(
            TestingOpenTelemetryConfiguration.class, OpenTelemetryAppenderAutoConfiguration.class);
    app.setDefaultProperties(properties);
    ConfigurableApplicationContext context = app.run();
    cleanup.deferCleanup(context);

    ListAppender<ILoggingEvent> listAppender = getListAppender();
    listAppender.list.clear();

    try (Scope ignore = Baggage.current().toBuilder().put("key", "value").build().makeCurrent()) {
      Span span = testing.getOpenTelemetry().getTracer("test").spanBuilder("test").startSpan();
      try (Scope ignore2 = span.makeCurrent()) {
        LoggerFactory.getLogger("test").info("test log message");
      }
    }

    assertThat(testing.logRecords()).isEmpty();
    assertThat(listAppender.list)
        .satisfiesExactly(event ->
            assertThat(event)
                .satisfies(
                    e -> assertThat(e.getMessage()).isEqualTo("test log message"),
                    e ->
                        assertThat(e.getMDCPropertyMap())
                            .containsOnlyKeys(
                                replacementConfigured ? "traceid" : "trace_id",
                                replacementConfigured ? "spanid" : "span_id",
                                replacementConfigured ? "traceflags" : "trace_flags",
                                "baggage.key")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"logback-test.xml", "logback-no-otel-appenders.xml"})
  void exportsOnlyApplicationMdc(String configurationFile) {
    Map<String, Object> properties = new HashMap<>();
    properties.put("logging.config", "classpath:" + configurationFile);
    properties.put("otel.instrumentation.logback-mdc.add-baggage", "true");
    properties.put(
        "otel.instrumentation.logback-appender.experimental.mdc-attributes.included", "*");
    properties.put(
        "otel.instrumentation.logback-appender.experimental.capture-code-attributes", false);

    SpringApplication app =
        new SpringApplication(
            TestingOpenTelemetryConfiguration.class, OpenTelemetryAppenderAutoConfiguration.class);
    app.setDefaultProperties(properties);
    ConfigurableApplicationContext context = app.run();
    cleanup.deferCleanup(context);
    testing.clearData();
    ListAppender<ILoggingEvent> listAppender = getListAppender();
    listAppender.list.clear();

    MDC.put("request-id", "123");
    MDC.put("span_id", "application-span");
    MDC.put("baggage.key", "application-baggage");
    Span span = testing.getOpenTelemetry().getTracer("test").spanBuilder("test").startSpan();
    cleanup.deferCleanup(span::end);
    try (Scope ignored = span.makeCurrent();
        Scope ignoredBaggage =
            Baggage.builder().put("key", "enriched-baggage").build().makeCurrent()) {
      LoggerFactory.getLogger("test").info("test log message");
    } finally {
      MDC.clear();
    }

    testing.waitAndAssertLogRecords(log ->
        log.hasBody("test log message")
            .hasSpanContext(span.getSpanContext())
            .hasAttributesSatisfyingExactly(
                equalTo(stringKey("request-id"), "123"),
                equalTo(stringKey("span_id"), "application-span"),
                equalTo(stringKey("baggage.key"), "application-baggage")));
    assertThat(listAppender.list)
        .singleElement()
        .satisfies(event ->
            assertThat(event.getMDCPropertyMap())
                .containsEntry("trace_id", span.getSpanContext().getTraceId())
                .containsEntry("span_id", span.getSpanContext().getSpanId())
                .containsEntry("baggage.key", "enriched-baggage")
                .containsEntry("request-id", "123"));
  }

  @Test
  void exportsMdcSanitizedByApplicationAppenderFilter() {
    Map<String, Object> properties = new HashMap<>();
    properties.put("logging.config", "classpath:logback-no-otel-appenders.xml");
    properties.put("otel.instrumentation.logback-mdc.add-baggage", "true");
    properties.put(
        "otel.instrumentation.logback-appender.experimental.mdc-attributes.included", "*");
    properties.put(
        "otel.instrumentation.logback-appender.experimental.capture-code-attributes", false);
    SpringApplication app =
        new SpringApplication(
            TestingOpenTelemetryConfiguration.class, OpenTelemetryAppenderAutoConfiguration.class);
    app.setDefaultProperties(properties);
    ConfigurableApplicationContext context = app.run();
    cleanup.deferCleanup(context);
    testing.clearData();
    ListAppender<ILoggingEvent> listAppender = getListAppender();
    listAppender.list.clear();
    listAppender.addFilter(
        new Filter<ILoggingEvent>() {
          @Override
          public FilterReply decide(ILoggingEvent event) {
            Map<String, String> mdc = event.getMDCPropertyMap();
            mdc.put("token", "redacted");
            mdc.remove("remove");
            mdc.put("added", "value");
            mdc.remove("span_id");
            mdc.put("baggage.key", "replacement");
            return FilterReply.NEUTRAL;
          }
        });
    MDC.put("token", "secret");
    MDC.put("remove", "secret");
    MDC.put("span_id", "original-span");
    MDC.put("trace_flags", "original-flags");
    MDC.put("baggage.key", "original-baggage");
    Span span = testing.getOpenTelemetry().getTracer("test").spanBuilder("test").startSpan();
    cleanup.deferCleanup(span::end);
    try (Scope ignored = span.makeCurrent();
        Scope ignoredBaggage =
            Baggage.builder()
                .put("key", "synthetic")
                .put("other", "hidden")
                .build()
                .makeCurrent()) {
      LoggerFactory.getLogger("test").info("sanitized log");
    } finally {
      MDC.clear();
      listAppender.clearAllFilters();
    }

    testing.waitAndAssertLogRecords(log ->
        log.hasBody("sanitized log")
            .hasSpanContext(span.getSpanContext())
            .hasAttributesSatisfyingExactly(
                equalTo(stringKey("token"), "redacted"),
                equalTo(stringKey("added"), "value"),
                equalTo(stringKey("trace_flags"), "original-flags"),
                equalTo(stringKey("baggage.key"), "replacement")));
    assertThat(listAppender.list)
        .singleElement()
        .satisfies(event ->
            assertThat(event.getMDCPropertyMap())
                .containsEntry("trace_id", span.getSpanContext().getTraceId())
                .containsEntry("baggage.other", "hidden")
                .doesNotContainKeys("remove", "span_id"));
  }

  @Test
  void shouldInitializeMdcAppender() {
    Map<String, Object> properties = new HashMap<>();
    properties.put("logging.config", "classpath:logback-no-otel-appenders.xml");
    properties.put("otel.instrumentation.logback-appender.enabled", "false");

    SpringApplication app =
        new SpringApplication(
            TestingOpenTelemetryConfiguration.class, OpenTelemetryAppenderAutoConfiguration.class);
    app.setDefaultProperties(properties);
    ConfigurableApplicationContext context = app.run();
    cleanup.deferCleanup(context);

    assertThat(countAppenders(openTelemetryAppenderClass)).isEqualTo(0);
    assertThat(countAppenders(openTelemetryMdcAppenderClass)).isEqualTo(1);

    ListAppender<ILoggingEvent> listAppender = getListAppender();
    listAppender.list.clear();

    Span span = testing.getOpenTelemetry().getTracer("test").spanBuilder("test").startSpan();
    try (Scope ignore = span.makeCurrent()) {
      LoggerFactory.getLogger("test").info("test log message");
    }

    assertThat(testing.logRecords()).isEmpty();
    assertThat(CustomListAppender.lastLogHadTraceId).isTrue();
    assertThat(listAppender.list)
        .satisfiesExactly(event ->
            assertThat(event)
                .satisfies(
                    e -> assertThat(e.getMessage()).isEqualTo("test log message"),
                    e ->
                        assertThat(e.getMDCPropertyMap())
                            .containsOnlyKeys("trace_id", "span_id", "trace_flags")));
  }

  @SuppressWarnings("unchecked")
  private static ListAppender<ILoggingEvent> getListAppender() {
    Logger logger = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
    ch.qos.logback.classic.Logger logbackLogger = (ch.qos.logback.classic.Logger) logger;

    ListAppender<ILoggingEvent> listAppender =
        (ListAppender<ILoggingEvent>) logbackLogger.getAppender("List");
    if (listAppender != null) {
      return listAppender;
    }

    AppenderAttachable<?> mdcAppender =
        (AppenderAttachable<?>) logbackLogger.getAppender("OpenTelemetryMdc");
    if (mdcAppender == null) {
      for (Iterator<Appender<ILoggingEvent>> i = logbackLogger.iteratorForAppenders();
          i.hasNext(); ) {
        Appender<ILoggingEvent> appender = i.next();
        if (appender
            instanceof io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender) {
          mdcAppender = (AppenderAttachable<?>) appender;
          break;
        }
      }
    }
    return (ListAppender<ILoggingEvent>) mdcAppender.getAppender("List");
  }

  private static int countAppenders(Appender<?> appender, Class<?> appenderClass) {
    int count = 0;
    if (appenderClass.isInstance(appender)) {
      count++;
    } else if (appender instanceof AppenderAttachable) {
      for (Iterator<? extends Appender<?>> iterator =
              ((AppenderAttachable<?>) appender).iteratorForAppenders();
          iterator.hasNext(); ) {
        Appender<?> childAppender = iterator.next();
        count += countAppenders(childAppender, appenderClass);
      }
    }
    return count;
  }

  private static int countAppenders(Class<?> appenderClass) {
    ILoggerFactory loggerFactorySpi = LoggerFactory.getILoggerFactory();
    if (!(loggerFactorySpi instanceof LoggerContext)) {
      return 0;
    }
    int count = 0;
    LoggerContext loggerContext = (LoggerContext) loggerFactorySpi;
    for (ch.qos.logback.classic.Logger logger : loggerContext.getLoggerList()) {
      Iterator<Appender<ILoggingEvent>> appenderIterator = logger.iteratorForAppenders();
      while (appenderIterator.hasNext()) {
        Appender<ILoggingEvent> appender = appenderIterator.next();
        count += countAppenders(appender, appenderClass);
      }
    }
    return count;
  }
}
