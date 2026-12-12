/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.logback.mdc.v1_0;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import ch.qos.logback.core.spi.AppenderAttachable;
import ch.qos.logback.core.spi.AppenderAttachableImpl;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.log.LoggingContextConstants;
import io.opentelemetry.instrumentation.logback.mdc.v1_0.internal.MdcContext;
import java.lang.reflect.Field;
import java.util.Iterator;
import java.util.Map;
import javax.annotation.Nullable;

public class OpenTelemetryAppender extends UnsynchronizedAppenderBase<ILoggingEvent>
    implements AppenderAttachable<ILoggingEvent> {
  @Nullable private static final Field MDC_MAP_FIELD;

  static {
    Field field;
    try {
      field = LoggingEvent.class.getDeclaredField("mdcPropertyMap");
      field.setAccessible(true);
    } catch (Exception ignored) {
      field = null;
    }
    MDC_MAP_FIELD = field;
  }

  private boolean addBaggage;
  private String traceIdKey = LoggingContextConstants.TRACE_ID;
  private String spanIdKey = LoggingContextConstants.SPAN_ID;
  private String traceFlagsKey = LoggingContextConstants.TRACE_FLAGS;

  private final AppenderAttachableImpl<ILoggingEvent> aai = new AppenderAttachableImpl<>();

  /**
   * When set to true this will enable addition of all baggage entries to MDC. This can be done by
   * adding the following to the logback.xml config for this appender. {@code
   * <addBaggage>true</addBaggage>}
   *
   * @param addBaggage True if baggage should be added to MDC
   */
  public void setAddBaggage(boolean addBaggage) {
    this.addBaggage = addBaggage;
  }

  /** Customize MDC key name for the trace id. */
  public void setTraceIdKey(String traceIdKey) {
    this.traceIdKey = traceIdKey;
  }

  /** Customize MDC key name for the span id. */
  public void setSpanIdKey(String spanIdKey) {
    this.spanIdKey = spanIdKey;
  }

  /** Customize MDC key name for the trace flags. */
  public void setTraceFlagsKey(String traceFlagsKey) {
    this.traceFlagsKey = traceFlagsKey;
  }

  private void processEvent(ILoggingEvent event) {
    if (MDC_MAP_FIELD == null || event.getClass() != LoggingEvent.class) {
      return;
    }

    Map<String, String> eventContext = event.getMDCPropertyMap();
    // Without a trace ID, the other correlation fields don't identify a trace.
    // Check only the trace ID to avoid extra lookups on the logging hot path.
    boolean hasExistingTraceCorrelation =
        eventContext != null && eventContext.containsKey(traceIdKey);
    Context context = Context.current();
    Baggage baggage = addBaggage ? Baggage.fromContext(context) : Baggage.empty();
    if (hasExistingTraceCorrelation && baggage.isEmpty()) {
      return;
    }

    Map<String, String> contextData = new MdcContext(eventContext);
    if (addBaggage) {
      baggage.forEach((key, value) -> {
        String baggageKey = "baggage." + key;
        if (!isCorrelationKey(baggageKey) && !contextData.containsKey(baggageKey)) {
          contextData.put(baggageKey, value.getValue());
        }
      });
    }
    if (!hasExistingTraceCorrelation) {
      SpanContext spanContext = Span.fromContext(context).getSpanContext();
      if (spanContext.isValid()) {
        putMissingCorrelationField(contextData, traceIdKey, spanContext.getTraceId());
        putMissingCorrelationField(contextData, spanIdKey, spanContext.getSpanId());
        putMissingCorrelationField(contextData, traceFlagsKey, spanContext.getTraceFlags().asHex());
      }
    }

    try {
      MDC_MAP_FIELD.set(event, contextData);
    } catch (IllegalAccessException ignored) {
      // setAccessible(true) was called on the field
    }
  }

  private boolean isCorrelationKey(String key) {
    return key.equals(traceIdKey) || key.equals(spanIdKey) || key.equals(traceFlagsKey);
  }

  private static void putMissingCorrelationField(
      Map<String, String> contextData, String key, String value) {
    if (!contextData.containsKey(key)) {
      contextData.put(key, value);
    }
  }

  @Override
  protected void append(ILoggingEvent event) {
    processEvent(event);
    aai.appendLoopOnAppenders(event);
  }

  @Override
  public void addAppender(Appender<ILoggingEvent> appender) {
    aai.addAppender(appender);
  }

  @Override
  public Iterator<Appender<ILoggingEvent>> iteratorForAppenders() {
    return aai.iteratorForAppenders();
  }

  @Override
  public Appender<ILoggingEvent> getAppender(String name) {
    return aai.getAppender(name);
  }

  @Override
  public boolean isAttached(Appender<ILoggingEvent> appender) {
    return aai.isAttached(appender);
  }

  @Override
  public void detachAndStopAllAppenders() {
    aai.detachAndStopAllAppenders();
  }

  @Override
  public boolean detachAppender(Appender<ILoggingEvent> appender) {
    return aai.detachAppender(appender);
  }

  @Override
  public boolean detachAppender(String name) {
    return aai.detachAppender(name);
  }
}
