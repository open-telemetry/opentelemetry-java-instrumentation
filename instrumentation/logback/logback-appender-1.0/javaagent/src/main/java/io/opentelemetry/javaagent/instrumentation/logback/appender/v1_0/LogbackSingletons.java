/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0;

import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.currentDispatch;
import static io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.suppressMdcEnrichment;

import ch.qos.logback.classic.spi.ILoggingEvent;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.incubator.config.internal.LoggingConfig;
import io.opentelemetry.instrumentation.api.incubator.config.internal.SelectorConfig;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.instrumentation.logback.appender.v1_0.internal.LoggingEventMapper;
import io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.Dispatch;
import io.opentelemetry.javaagent.bootstrap.logback.LogbackMdcState.EventState;
import java.util.HashMap;
import java.util.Map;

public class LogbackSingletons {

  private static final LoggingEventMapper mapper;
  public static final VirtualField<ILoggingEvent, EventState> EVENT_STATE =
      VirtualField.find(ILoggingEvent.class, EventState.class);
  public static final boolean CAPTURE_MDC_AFTER_APPENDERS;
  public static final boolean CAPTURE_CODE_ATTRIBUTES;

  static {
    DeclarativeConfigProperties config =
        DeclarativeConfigUtil.getInstrumentationConfig(
            GlobalOpenTelemetry.get(), "logback_appender");

    boolean captureExperimentalAttributes =
        config.getBoolean("experimental_log_attributes/development", false);
    boolean captureCodeAttributes = config.getBoolean("capture_code_attributes/development", false);
    CAPTURE_CODE_ATTRIBUTES = captureCodeAttributes;
    CAPTURE_MDC_AFTER_APPENDERS =
        config.getBoolean("capture_mdc_after_appenders/development", false);
    boolean captureMarkerAttribute =
        config.getBoolean("capture_marker_attribute/development", false);
    boolean captureTemplate = config.getBoolean("capture_template/development", false);
    boolean captureArguments = config.getBoolean("capture_arguments/development", false);
    IncludeExclude mdcAttributes =
        SelectorConfig.resolveSelector(config, "logback-appender", "mdc-attributes");
    IncludeExclude loggerContextAttributes =
        SelectorConfig.resolveSelector(config, "logback-appender", "logger-context-attributes");
    IncludeExclude structuredAttributes =
        LoggingConfig.resolveStructuredAttributes(GlobalOpenTelemetry.get());

    mapper =
        LoggingEventMapper.builder()
            .setCaptureExperimentalAttributes(captureExperimentalAttributes)
            .setMdcAttributes(mdcAttributes)
            .setMdcReader(event -> {
              if (CAPTURE_MDC_AFTER_APPENDERS) {
                Dispatch dispatch = currentDispatch().get();
                if (dispatch == null
                    || !dispatch.isFor(event)
                    || dispatch.hasFailed()
                    || dispatch.getApplicationMdc() == null) {
                  // A custom event getter may fail MDC capture during mapping itself.
                  // Abort emission rather than export an incomplete or untracked record.
                  throw new IllegalStateException("Logback MDC capture failed");
                }
                return dispatch.getApplicationMdc();
              }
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

  public static void publishMdc(ILoggingEvent event, Dispatch dispatch) throws Throwable {
    if (!dispatch.isFor(event) || !dispatch.isMdcInitialized()) {
      return;
    }
    try {
      Map<String, String> mdc = dispatch.getMdc();
      if (mdc != null) {
        EVENT_STATE.set(event, new EventState(new HashMap<>(mdc)));
      }
    } catch (Throwable t) {
      dispatch.fail();
      throw t;
    }
  }

  private LogbackSingletons() {}
}
