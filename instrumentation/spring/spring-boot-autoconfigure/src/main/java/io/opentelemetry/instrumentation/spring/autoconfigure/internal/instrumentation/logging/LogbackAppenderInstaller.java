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
import org.slf4j.ILoggerFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationEnvironmentPreparedEvent;
import org.springframework.core.env.ConfigurableEnvironment;

class LogbackAppenderInstaller {

  static void install(ApplicationEnvironmentPreparedEvent event) {
    ConfigurableEnvironment environment = event.getEnvironment();
    DeclarativeConfigProperties javaConfig =
        EarlyInstrumentationConfig.create(environment).get("java");
    Optional<io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender>
        existingMdcAppender =
            findAppender(
                io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender.class);
    if (existingMdcAppender.isPresent()) {
      initializeMdcAppenderFromProperties(javaConfig, existingMdcAppender.get());
    } else if (isAppenderAddable(environment, "logback-mdc")) {
      addMdcAppender(javaConfig);
    }

    Optional<OpenTelemetryAppender> existingOpenTelemetryAppender =
        findAppender(OpenTelemetryAppender.class);
    if (existingOpenTelemetryAppender.isPresent()) {
      reInitializeOpenTelemetryAppender(javaConfig, existingOpenTelemetryAppender.get());
    } else if (isAppenderAddable(environment, "logback-appender")) {
      addOpenTelemetryAppender(javaConfig);
    }
  }

  private static boolean isAppenderAddable(ConfigurableEnvironment environment, String name) {
    return EarlyConfig.otelEnabled(environment)
        && EarlyConfig.isInstrumentationEnabled(environment, name, true);
  }

  private static void reInitializeOpenTelemetryAppender(
      DeclarativeConfigProperties javaConfig, OpenTelemetryAppender openTelemetryAppender) {
    // The OpenTelemetry appender is stopped and restarted from the
    // org.springframework.boot.context.logging.LoggingApplicationListener.initialize
    // method.
    // The OpenTelemetryAppender initializes the LoggingEventMapper in the start() method. So, here
    // we stop the OpenTelemetry appender before its re-initialization and its restart.
    openTelemetryAppender.stop();
    initializeOpenTelemetryAppenderFromProperties(javaConfig, openTelemetryAppender);
    openTelemetryAppender.start();
  }

  private static void addOpenTelemetryAppender(DeclarativeConfigProperties javaConfig) {
    ch.qos.logback.classic.Logger logbackLogger =
        (ch.qos.logback.classic.Logger)
            LoggerFactory.getILoggerFactory().getLogger(Logger.ROOT_LOGGER_NAME);
    OpenTelemetryAppender openTelemetryAppender = new OpenTelemetryAppender();
    openTelemetryAppender.setContext(logbackLogger.getLoggerContext());
    initializeOpenTelemetryAppenderFromProperties(javaConfig, openTelemetryAppender);
    openTelemetryAppender.start();
    logbackLogger.addAppender(openTelemetryAppender);
  }

  private static void initializeOpenTelemetryAppenderFromProperties(
      DeclarativeConfigProperties javaConfig, OpenTelemetryAppender openTelemetryAppender) {
    DeclarativeConfigProperties config = javaConfig.get("logback_appender");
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

    initializeMdcAttributesFromProperties(config, openTelemetryAppender);
    initializeLoggerContextAttributesFromProperties(config, openTelemetryAppender);
    initializeStructuredAttributesFromProperties(
        javaConfig.get("common").get("logging"), openTelemetryAppender);
  }

  // visible for testing
  static void initializeStructuredAttributesFromProperties(
      DeclarativeConfigProperties loggingConfig, OpenTelemetryAppender openTelemetryAppender) {
    openTelemetryAppender.setStructuredAttributes(
        readSelector(loggingConfig.get("structured_attributes")));
  }

  // visible for testing
  @SuppressWarnings("deprecation") // the deprecated setter preserves the deprecated semantics
  static void initializeMdcAttributesFromProperties(
      DeclarativeConfigProperties config, OpenTelemetryAppender openTelemetryAppender) {
    IncludeExclude selector = readSelector(config.get("mdc_attributes/development"));
    List<String> deprecated = null;
    if (selector.isEmpty()) {
      // Deprecated fallback; the appender reports its use.
      deprecated = config.getScalarList("capture_mdc_attributes/development", String.class);
      if (deprecated == null || deprecated.isEmpty()) {
        return;
      }
    }

    // configuration properties replace the MDC settings of an appender declared in logback.xml, so
    // every source the appender resolves is set, including the ones that are not configured
    openTelemetryAppender.setMdcAttributes(selector);
    openTelemetryAppender.setMdcAttributesIncluded(null);
    openTelemetryAppender.setMdcAttributesExcluded(null);
    // the deprecated appender setting splits its value on commas, so joining the configured keys
    // reproduces them exactly, including the single "*" that selects every MDC key
    openTelemetryAppender.setCaptureMdcAttributes(
        deprecated == null ? null : String.join(",", deprecated));
  }

  // visible for testing
  @SuppressWarnings("deprecation") // the deprecated setter preserves the deprecated semantics
  static void initializeLoggerContextAttributesFromProperties(
      DeclarativeConfigProperties config, OpenTelemetryAppender openTelemetryAppender) {
    IncludeExclude selector = readSelector(config.get("logger_context_attributes/development"));
    Boolean deprecated = null;
    if (selector.isEmpty()) {
      // Deprecated fallback; the appender reports its use.
      deprecated = config.getBoolean("capture_logger_context_attributes/development");
      if (deprecated == null) {
        return;
      }
    }

    // configuration properties replace the logger context settings of an appender declared in
    // logback.xml, so every source the appender resolves is set, including the ones that are not
    // configured
    openTelemetryAppender.setLoggerContextAttributes(selector);
    openTelemetryAppender.setLoggerContextAttributesIncluded(null);
    openTelemetryAppender.setLoggerContextAttributesExcluded(null);
    // reaching here with an empty selector implies that the deprecated property is configured, so
    // the settings declared in logback.xml never survive as a fallback
    if (deprecated != null) {
      openTelemetryAppender.setCaptureLoggerContext(deprecated);
    }
  }

  private static IncludeExclude readSelector(DeclarativeConfigProperties config) {
    return IncludeExclude.builder()
        .setIncluded(config.getScalarList("included", String.class, emptyList()))
        .setExcluded(config.getScalarList("excluded", String.class, emptyList()))
        .build();
  }

  private static void addMdcAppender(DeclarativeConfigProperties javaConfig) {
    ch.qos.logback.classic.Logger logbackLogger =
        (ch.qos.logback.classic.Logger)
            LoggerFactory.getILoggerFactory().getLogger(Logger.ROOT_LOGGER_NAME);
    io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender openTelemetryAppender =
        new io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender();
    initializeMdcAppenderFromProperties(javaConfig, openTelemetryAppender);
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
      DeclarativeConfigProperties javaConfig,
      io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender
          openTelemetryAppender) {
    Boolean addBaggage = javaConfig.get("logback_mdc").getBoolean("add_baggage");
    if (addBaggage != null) {
      openTelemetryAppender.setAddBaggage(addBaggage);
    }

    DeclarativeConfigProperties loggingConfig = javaConfig.get("common").get("logging");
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
