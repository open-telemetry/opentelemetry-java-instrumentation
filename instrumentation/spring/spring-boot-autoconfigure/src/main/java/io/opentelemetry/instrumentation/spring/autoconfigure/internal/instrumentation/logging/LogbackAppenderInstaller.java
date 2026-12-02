/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure.internal.instrumentation.logging;

import static java.util.Collections.emptyList;

import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.spi.AppenderAttachable;
import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender;
import io.opentelemetry.instrumentation.spring.autoconfigure.internal.EarlyConfig;
import io.opentelemetry.instrumentation.spring.autoconfigure.internal.properties.EarlyInstrumentationConfig;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import org.slf4j.ILoggerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.core.env.ConfigurableEnvironment;

class LogbackAppenderInstaller {

  static void install(ApplicationEnvironmentPreparedEvent applicationEnvironmentPreparedEvent) {
    Optional<io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender>
        existingMdcAppender =
            findAppender(
                io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender.class);
    if (existingMdcAppender.isPresent()) {
      initializeMdcAppenderFromProperties(
          applicationEnvironmentPreparedEvent, existingMdcAppender.get());
    } else if (isLogbackMdcAppenderAddable(applicationEnvironmentPreparedEvent)) {
      addMdcAppender(applicationEnvironmentPreparedEvent);
    }

    Optional<OpenTelemetryAppender> existingOpenTelemetryAppender =
        findAppender(OpenTelemetryAppender.class);
    if (existingOpenTelemetryAppender.isPresent()) {
      reInitializeOpenTelemetryAppender(
          existingOpenTelemetryAppender, applicationEnvironmentPreparedEvent);
    } else if (isLogbackAppenderAddable(applicationEnvironmentPreparedEvent)) {
      addOpenTelemetryAppender(applicationEnvironmentPreparedEvent);
    }
  }

  private static boolean isLogbackAppenderAddable(ApplicationEnvironmentPreparedEvent event) {
    return isAppenderAddable(event, "logback-appender");
  }

  private static boolean isLogbackMdcAppenderAddable(ApplicationEnvironmentPreparedEvent event) {
    return isAppenderAddable(event, "logback-mdc");
  }

  private static boolean isAppenderAddable(ApplicationEnvironmentPreparedEvent event, String name) {
    ConfigurableEnvironment environment = event.getEnvironment();
    return EarlyConfig.otelEnabled(environment)
        && EarlyConfig.isInstrumentationEnabled(environment, name, true);
  }

  private static void reInitializeOpenTelemetryAppender(
      Optional<OpenTelemetryAppender> existingOpenTelemetryAppender,
      ApplicationEnvironmentPreparedEvent applicationEnvironmentPreparedEvent) {
    OpenTelemetryAppender openTelemetryAppender = existingOpenTelemetryAppender.get();
    // The OpenTelemetry appender is stopped and restarted from the
    // org.springframework.boot.context.logging.LoggingApplicationListener.initialize
    // method.
    // The OpenTelemetryAppender initializes the LoggingEventMapper in the start() method. So, here
    // we stop the OpenTelemetry appender before its re-initialization and its restart.
    openTelemetryAppender.stop();
    initializeOpenTelemetryAppenderFromProperties(
        applicationEnvironmentPreparedEvent, openTelemetryAppender);
    openTelemetryAppender.start();
  }

  private static void addOpenTelemetryAppender(
      ApplicationEnvironmentPreparedEvent applicationEnvironmentPreparedEvent) {
    ch.qos.logback.classic.Logger logbackLogger =
        (ch.qos.logback.classic.Logger)
            LoggerFactory.getILoggerFactory().getLogger(Logger.ROOT_LOGGER_NAME);
    OpenTelemetryAppender openTelemetryAppender = new OpenTelemetryAppender();
    openTelemetryAppender.setContext(logbackLogger.getLoggerContext());
    initializeOpenTelemetryAppenderFromProperties(
        applicationEnvironmentPreparedEvent, openTelemetryAppender);
    openTelemetryAppender.start();
    logbackLogger.addAppender(openTelemetryAppender);
  }

  private static void initializeOpenTelemetryAppenderFromProperties(
      ApplicationEnvironmentPreparedEvent applicationEnvironmentPreparedEvent,
      OpenTelemetryAppender openTelemetryAppender) {

    DeclarativeConfigProperties config =
        EarlyInstrumentationConfig.create(applicationEnvironmentPreparedEvent.getEnvironment())
            .get("java")
            .get("logback_appender");
    Boolean codeAttribute = config.getBoolean("capture_code_attributes/development");
    if (codeAttribute != null) {
      openTelemetryAppender.setCaptureCodeAttributes(codeAttribute);
    }

    Boolean markerAttribute = config.getBoolean("capture_marker_attribute/development");
    if (markerAttribute != null) {
      openTelemetryAppender.setCaptureMarkerAttribute(markerAttribute);
    }

    Boolean logAttributes = config.getBoolean("experimental_log_attributes/development");
    if (logAttributes != null) {
      openTelemetryAppender.setCaptureExperimentalAttributes(logAttributes);
    }

    Boolean captureTemplate = config.getBoolean("capture_template/development");
    if (captureTemplate != null) {
      openTelemetryAppender.setCaptureTemplate(captureTemplate);
    }

    Boolean captureArguments = config.getBoolean("capture_arguments/development");
    if (captureArguments != null) {
      openTelemetryAppender.setCaptureArguments(captureArguments);
    }

    initializeMdcAttributesFromProperties(
        applicationEnvironmentPreparedEvent.getEnvironment(), openTelemetryAppender);
    initializeLoggerContextAttributesFromProperties(
        applicationEnvironmentPreparedEvent.getEnvironment(), openTelemetryAppender);
    initializeStructuredAttributesFromProperties(
        applicationEnvironmentPreparedEvent.getEnvironment(), openTelemetryAppender);
  }

  // visible for testing
  static void initializeStructuredAttributesFromProperties(
      ConfigurableEnvironment environment, OpenTelemetryAppender openTelemetryAppender) {
    IncludeExclude selector =
        StructuredAttributesConfig.getSelector(EarlyInstrumentationConfig.create(environment));
    openTelemetryAppender.setStructuredAttributes(selector);
  }

  // the appender resolves the precedence between these settings, ignoring the deprecated one when
  // a non-empty selector is configured
  // visible for testing
  @SuppressWarnings("deprecation") // the deprecated setter preserves the deprecated semantics
  static void initializeMdcAttributesFromProperties(
      ConfigurableEnvironment environment, OpenTelemetryAppender openTelemetryAppender) {
    DeclarativeConfigProperties config =
        EarlyInstrumentationConfig.create(environment).get("java").get("logback_appender");
    DeclarativeConfigProperties selector = config.get("mdc_attributes/development");
    List<String> included = selector.getScalarList("included", String.class);
    List<String> excluded = selector.getScalarList("excluded", String.class);
    // Deprecated setting; the appender resolves precedence and reports its use.
    List<String> deprecated =
        config.getScalarList("capture_mdc_attributes/development", String.class);
    // an empty selector property is equivalent to an unset one, matching how the same flat
    // properties are read outside of Spring, where empty values cannot be distinguished from unset
    // ones
    if (isEmpty(included) && isEmpty(excluded) && isEmpty(deprecated)) {
      return;
    }

    // configuration properties replace the MDC settings of an appender declared in logback.xml, so
    // every source the appender resolves is set, including the ones that are not configured
    openTelemetryAppender.setMdcAttributes(
        IncludeExclude.builder()
            .setIncluded(included == null ? emptyList() : included)
            .setExcluded(excluded == null ? emptyList() : excluded)
            .build());
    openTelemetryAppender.setMdcAttributesIncluded(null);
    openTelemetryAppender.setMdcAttributesExcluded(null);
    // the deprecated appender setting splits its value on commas, so joining the configured keys
    // reproduces them exactly, including the single "*" that selects every MDC key
    openTelemetryAppender.setCaptureMdcAttributes(
        deprecated == null ? null : String.join(",", deprecated));
  }

  // the appender resolves the precedence between these settings, ignoring the deprecated one when
  // a non-empty selector is configured
  // visible for testing
  @SuppressWarnings("deprecation") // the deprecated setter preserves the deprecated semantics
  static void initializeLoggerContextAttributesFromProperties(
      ConfigurableEnvironment environment, OpenTelemetryAppender openTelemetryAppender) {
    DeclarativeConfigProperties config =
        EarlyInstrumentationConfig.create(environment).get("java").get("logback_appender");
    DeclarativeConfigProperties selector = config.get("logger_context_attributes/development");
    List<String> included = selector.getScalarList("included", String.class);
    List<String> excluded = selector.getScalarList("excluded", String.class);
    // Deprecated setting; the appender resolves precedence and reports its use.
    Boolean deprecated = config.getBoolean("capture_logger_context_attributes/development");
    // an empty selector property is equivalent to an unset one, matching how the same flat
    // properties are read outside of Spring, where empty values cannot be distinguished from unset
    // ones
    if (isEmpty(included) && isEmpty(excluded) && deprecated == null) {
      return;
    }

    // configuration properties replace the logger context settings of an appender declared in
    // logback.xml, so every source the appender resolves is set, including the ones that are not
    // configured
    openTelemetryAppender.setLoggerContextAttributes(
        IncludeExclude.builder()
            .setIncluded(included == null ? emptyList() : included)
            .setExcluded(excluded == null ? emptyList() : excluded)
            .build());
    openTelemetryAppender.setLoggerContextAttributesIncluded(null);
    openTelemetryAppender.setLoggerContextAttributesExcluded(null);
    // reaching here with an empty selector implies that the deprecated property is configured, so
    // the settings declared in logback.xml never survive as a fallback
    if (deprecated != null) {
      openTelemetryAppender.setCaptureLoggerContext(deprecated);
    }
  }

  private static boolean isEmpty(@Nullable List<String> values) {
    return values == null || values.isEmpty();
  }

  private static void addMdcAppender(
      ApplicationEnvironmentPreparedEvent applicationEnvironmentPreparedEvent) {
    ch.qos.logback.classic.Logger logbackLogger =
        (ch.qos.logback.classic.Logger)
            LoggerFactory.getILoggerFactory().getLogger(Logger.ROOT_LOGGER_NAME);
    io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender openTelemetryAppender =
        new io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender();
    initializeMdcAppenderFromProperties(applicationEnvironmentPreparedEvent, openTelemetryAppender);
    openTelemetryAppender.start();
    logbackLogger.addAppender(openTelemetryAppender);
    // move existing appenders under otel mdc appender, so they could observe the added mdc values
    for (Iterator<Appender<ILoggingEvent>> i = logbackLogger.iteratorForAppenders();
        i.hasNext(); ) {
      Appender<ILoggingEvent> appender = i.next();
      if (appender != openTelemetryAppender) {
        openTelemetryAppender.addAppender(appender);
        logbackLogger.detachAppender(appender);
      }
    }
  }

  private static void initializeMdcAppenderFromProperties(
      ApplicationEnvironmentPreparedEvent applicationEnvironmentPreparedEvent,
      io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender
          openTelemetryAppender) {

    DeclarativeConfigProperties config =
        EarlyInstrumentationConfig.create(applicationEnvironmentPreparedEvent.getEnvironment())
            .get("java");
    Boolean addBaggage = config.get("logback_mdc").getBoolean("add_baggage");
    if (addBaggage != null) {
      openTelemetryAppender.setAddBaggage(addBaggage);
    }

    DeclarativeConfigProperties loggingConfig = config.get("common").get("logging");
    String traceIdKey = loggingConfig.getString("trace_id_key");
    if (traceIdKey != null) {
      openTelemetryAppender.setTraceIdKey(traceIdKey);
    }

    String spanIdKey = loggingConfig.getString("span_id_key");
    if (spanIdKey != null) {
      openTelemetryAppender.setSpanIdKey(spanIdKey);
    }

    String traceFlagsKey = loggingConfig.getString("trace_flags_key");
    if (traceFlagsKey != null) {
      openTelemetryAppender.setTraceFlagsKey(traceFlagsKey);
    }
  }

  private static <T> Optional<T> findAppender(Class<T> appenderClass) {
    ILoggerFactory loggerFactorySpi = LoggerFactory.getILoggerFactory();
    if (!(loggerFactorySpi instanceof LoggerContext)) {
      return Optional.empty();
    }
    LoggerContext loggerContext = (LoggerContext) loggerFactorySpi;
    for (ch.qos.logback.classic.Logger logbackLogger : loggerContext.getLoggerList()) {
      Iterator<Appender<ILoggingEvent>> appenderIterator = logbackLogger.iteratorForAppenders();
      while (appenderIterator.hasNext()) {
        Appender<ILoggingEvent> appender = appenderIterator.next();
        Optional<T> result = findAppender(appenderClass, appender);
        if (result.isPresent()) {
          return result;
        }
      }
    }
    return Optional.empty();
  }

  private static <T> Optional<T> findAppender(Class<T> appenderClass, Appender<?> appender) {
    if (appenderClass.isInstance(appender)) {
      T openTelemetryAppender = appenderClass.cast(appender);
      return Optional.of(openTelemetryAppender);
    } else if (appender instanceof AppenderAttachable) {
      for (Iterator<? extends Appender<?>> iterator =
              ((AppenderAttachable<?>) appender).iteratorForAppenders();
          iterator.hasNext(); ) {
        Appender<?> childAppender = iterator.next();
        Optional<T> result = findAppender(appenderClass, childAppender);
        if (result.isPresent()) {
          return result;
        }
      }
    }
    return Optional.empty();
  }

  private LogbackAppenderInstaller() {}
}
