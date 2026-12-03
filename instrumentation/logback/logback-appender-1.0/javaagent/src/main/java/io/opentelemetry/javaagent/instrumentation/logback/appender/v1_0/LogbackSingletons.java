/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0;

import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.suppressMdcEnrichment;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.incubator.config.internal.LoggingConfig;
import io.opentelemetry.instrumentation.api.incubator.config.internal.SelectorConfig;
import io.opentelemetry.instrumentation.logback.appender.v1_0.internal.LoggingEventMapper;

public class LogbackSingletons {

  private static final LoggingEventMapper mapper;

  static {
    DeclarativeConfigProperties config =
        DeclarativeConfigUtil.getInstrumentationConfig(
            GlobalOpenTelemetry.get(), "logback_appender");

    boolean captureExperimentalAttributes =
        config.getBoolean("experimental_log_attributes/development", false);
    boolean captureCodeAttributes = config.getBoolean("capture_code_attributes/development", false);
    boolean captureMarkerAttribute =
        config.getBoolean("capture_marker_attribute/development", false);
    boolean captureTemplate = config.getBoolean("capture_template/development", false);
    boolean captureArguments = config.getBoolean("capture_arguments/development", false);
    IncludeExclude resolvedMdcAttributes =
        SelectorConfig.resolveSelector(config, "logback-appender", "mdc-attributes");
    IncludeExclude mdcAttributes =
        resolvedMdcAttributes == null ? IncludeExclude.builder().build() : resolvedMdcAttributes;
    IncludeExclude resolvedLoggerContextAttributes =
        SelectorConfig.resolveSelector(config, "logback-appender", "logger-context-attributes");
    IncludeExclude loggerContextAttributes =
        resolvedLoggerContextAttributes == null
            ? IncludeExclude.builder().build()
            : resolvedLoggerContextAttributes;
    IncludeExclude structuredAttributes =
        LoggingConfig.resolveStructuredAttributes(GlobalOpenTelemetry.get());

    mapper =
        LoggingEventMapper.builder()
            .setCaptureExperimentalAttributes(captureExperimentalAttributes)
            .setMdcAttributes(mdcAttributes)
            .setMdcReader(event -> {
              // Read application-owned MDC without exporting agent-added values.
              // Suppress enrichment only for this event, so nested logs from a custom MDC
              // getter still receive enrichment.
              Object previous = suppressMdcEnrichment().set(event);
              try {
                return event.getMDCPropertyMap();
              } finally {
                suppressMdcEnrichment().restore(previous);
              }
            })
            .setCaptureCodeAttributes(captureCodeAttributes)
            .setCaptureMarkerAttribute(captureMarkerAttribute)
            .setStructuredAttributes(structuredAttributes)
            .setLoggerContextAttributes(loggerContextAttributes)
            .setCaptureTemplate(captureTemplate)
            .setCaptureArguments(captureArguments)
            .build();
  }

  public static LoggingEventMapper mapper() {
    return mapper;
  }

  private LogbackSingletons() {}
}
