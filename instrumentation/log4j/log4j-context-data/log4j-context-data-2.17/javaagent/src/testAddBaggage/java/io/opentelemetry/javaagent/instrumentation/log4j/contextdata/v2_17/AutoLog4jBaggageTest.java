/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17;

import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.log4j.contextdata.ListAppender;
import io.opentelemetry.instrumentation.log4j.contextdata.Log4j2BaggageTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.Map;
import org.apache.logging.log4j.CloseableThreadContext;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.ThreadContext;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.AppenderRef;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.util.ContextDataProvider;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class AutoLog4jBaggageTest extends Log4j2BaggageTest {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Override
  public InstrumentationExtension getInstrumentationExtension() {
    return testing;
  }

  @ParameterizedTest
  @EnumSource(TraceIdSource.class)
  @SuppressWarnings("deprecation") // LoggerConfig's builder is unavailable in Log4j 2.17.
  void testPartialCorrelation(TraceIdSource source) {
    String traceId = "application-trace-id";
    String loggerName = "TestLogger.partial";
    LoggerContext loggerContext = (LoggerContext) LogManager.getContext(false);
    Configuration configuration = loggerContext.getConfiguration();
    Property[] properties =
        source == TraceIdSource.LOGGER_PROPERTY
            ? new Property[] {Property.createProperty("trace_id", traceId)}
            : new Property[0];
    LoggerConfig loggerConfig =
        LoggerConfig.createLogger(
            "true",
            Level.INFO,
            loggerName,
            "false",
            new AppenderRef[0],
            properties,
            configuration,
            null);

    Map<String, String> threadContext = emptyMap();
    if (source == TraceIdSource.PROVIDER) {
      threadContext = singletonMap("provider.trace_id", traceId);
    } else if (source == TraceIdSource.THREAD_CONTEXT) {
      threadContext = singletonMap("trace_id", traceId);
    }
    configuration.addLogger(loggerName, loggerConfig);
    try {
      loggerContext.updateLoggers();
      try (Scope ignored =
              Baggage.builder().put("baggage_key", "baggage_value").build().makeCurrent();
          CloseableThreadContext.Instance ignoredContext =
              CloseableThreadContext.putAll(threadContext)) {
        Span span =
            testing.runWithSpan(
                "test",
                () -> {
                  LogManager.getLogger(loggerName).info("partial correlation");
                  return Span.current();
                });

        assertThat(ListAppender.get().getEvents())
            .satisfiesExactly(event -> {
              assertThat(event.getContextData()).containsEntry("trace_id", traceId);
              assertThat(event.getContextData().get("span_id"))
                  .isEqualTo(
                      source == TraceIdSource.THREAD_CONTEXT
                          ? null
                          : span.getSpanContext().getSpanId());
              assertThat(event.getContextData().get("trace_flags"))
                  .isEqualTo(
                      source == TraceIdSource.THREAD_CONTEXT
                          ? null
                          : span.getSpanContext().getTraceFlags().asHex());
              assertThat(event.getContextData().get("baggage.baggage_key"))
                  .isEqualTo(source == TraceIdSource.THREAD_CONTEXT ? null : "baggage_value");
            });
      }
    } finally {
      configuration.removeLogger(loggerName);
      loggerContext.updateLoggers();
    }
  }

  private enum TraceIdSource {
    LOGGER_PROPERTY,
    PROVIDER,
    THREAD_CONTEXT
  }

  public static class TraceIdProvider implements ContextDataProvider {
    @Override
    public Map<String, String> supplyContextData() {
      String traceId = ThreadContext.get("provider.trace_id");
      return traceId == null ? emptyMap() : singletonMap("trace_id", traceId);
    }
  }
}
