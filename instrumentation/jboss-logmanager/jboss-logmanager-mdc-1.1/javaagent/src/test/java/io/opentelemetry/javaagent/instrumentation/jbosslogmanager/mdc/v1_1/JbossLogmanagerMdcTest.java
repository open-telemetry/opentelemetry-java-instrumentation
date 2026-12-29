/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jbosslogmanager.mdc.v1_1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.stream.Stream;
import org.jboss.logmanager.ExtLogRecord;
import org.jboss.logmanager.Level;
import org.jboss.logmanager.LogContext;
import org.jboss.logmanager.Logger;
import org.jboss.logmanager.MDC;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class JbossLogmanagerMdcTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  private static class LogHandler extends Handler {
    private final List<ExtLogRecord> logRecords;

    LogHandler(List<ExtLogRecord> logRecords) {
      this.logRecords = logRecords;
    }

    @Override
    public void publish(LogRecord record) {
      logRecords.add((ExtLogRecord) record);
    }

    @Override
    public void flush() {}

    @Override
    public void close() {}
  }

  @Test
  void noIdsGeneratedWhenNoSpanProvided() {
    Logger logger = LogContext.getLogContext().getLogger("noIdsGeneratedWhenNoSpanProvided");
    LinkedList<ExtLogRecord> logRecords = new LinkedList<>();
    LogHandler handler = new LogHandler(logRecords);

    logger.setLevel(Level.INFO);
    logger.addHandler(handler);
    try {
      logger.info("log message 1");

      assertThat(logRecords).extracting(ExtLogRecord::getMessage).containsExactly("log message 1");

      ExtLogRecord logRecord = logRecords.get(0);
      assertThat(logRecord.getMdc("trace_id")).isNull();
      assertThat(logRecord.getMdc("span_id")).isNull();
      assertThat(logRecord.getMdc("trace_flags")).isNull();
    } finally {
      logger.removeHandler(handler);
    }
  }

  @Test
  void idsGeneratedWhenSpanProvided() throws ReflectiveOperationException {
    Logger logger = LogContext.getLogContext().getLogger("idsGeneratedWhenSpanProvided");
    logger.setLevel(Level.DEBUG);
    LinkedList<ExtLogRecord> logRecords = new LinkedList<>();
    LogHandler handler = new LogHandler(logRecords);
    logger.addHandler(handler);
    try {
      Span span1 =
          testing.runWithSpan(
              "test 1",
              () -> {
                logger.info("log message 1");
                return Span.current();
              });

      logger.info("log message 2");

      Span span2 =
          testing.runWithSpan(
              "test 2",
              () -> {
                logger.info("log message 3");
                return Span.current();
              });

      assertThat(logRecords)
          .extracting(ExtLogRecord::getMessage)
          .containsExactly("log message 1", "log message 2", "log message 3");

      ExtLogRecord firstLogRecord = logRecords.get(0);
      ExtLogRecord secondLogRecord = logRecords.get(1);
      ExtLogRecord thirdLogRecord = logRecords.get(2);

      Method getMdcCopy = null;
      try {
        getMdcCopy = firstLogRecord.getClass().getMethod("getMdcCopy");
      } catch (NoSuchMethodException ignored) {
        // ignored
      }

      assertThat(firstLogRecord.getMdc("trace_id")).isEqualTo(span1.getSpanContext().getTraceId());
      assertThat(firstLogRecord.getMdc("span_id")).isEqualTo(span1.getSpanContext().getSpanId());
      assertThat(firstLogRecord.getMdc("trace_flags"))
          .isEqualTo(span1.getSpanContext().getTraceFlags().asHex());

      if (getMdcCopy != null) {
        @SuppressWarnings("unchecked")
        Map<String, String> copiedMdc = (Map<String, String>) getMdcCopy.invoke(firstLogRecord);
        assertThat(copiedMdc.get("trace_id")).isEqualTo(span1.getSpanContext().getTraceId());
        assertThat(copiedMdc.get("span_id")).isEqualTo(span1.getSpanContext().getSpanId());
        assertThat(copiedMdc.get("trace_flags"))
            .isEqualTo(span1.getSpanContext().getTraceFlags().asHex());
      }

      assertThat(secondLogRecord.getMdc("trace_id")).isNull();
      assertThat(secondLogRecord.getMdc("span_id")).isNull();
      assertThat(secondLogRecord.getMdc("trace_flags")).isNull();

      assertThat(thirdLogRecord.getMdc("trace_id")).isEqualTo(span2.getSpanContext().getTraceId());
      assertThat(thirdLogRecord.getMdc("span_id")).isEqualTo(span2.getSpanContext().getSpanId());
      assertThat(thirdLogRecord.getMdc("trace_flags"))
          .isEqualTo(span2.getSpanContext().getTraceFlags().asHex());

      if (getMdcCopy != null) {
        @SuppressWarnings("unchecked")
        Map<String, String> copiedMdc = (Map<String, String>) getMdcCopy.invoke(thirdLogRecord);
        assertThat(copiedMdc.get("trace_id")).isEqualTo(span2.getSpanContext().getTraceId());
        assertThat(copiedMdc.get("span_id")).isEqualTo(span2.getSpanContext().getSpanId());
        assertThat(copiedMdc.get("trace_flags"))
            .isEqualTo(span2.getSpanContext().getTraceFlags().asHex());
      }
    } finally {
      logger.removeHandler(handler);
    }
  }

  @ParameterizedTest
  @MethodSource("traceCorrelationScenarios")
  void traceCorrelationInLiveAndSnapshotMdc(
      Map<String, String> applicationValues, boolean withSpan, boolean snapshot)
      throws ReflectiveOperationException {
    Logger logger = LogContext.getLogContext().getLogger("partialCorrelationValues");
    logger.setLevel(Level.INFO);
    String traceIdKey =
        System.getProperty("otel.instrumentation.common.logging.trace-id-key", "trace_id");
    String spanIdKey =
        System.getProperty("otel.instrumentation.common.logging.span-id-key", "span_id");
    String traceFlagsKey =
        System.getProperty("otel.instrumentation.common.logging.trace-flags-key", "trace_flags");
    Method getMdcCopy = null;
    try {
      getMdcCopy = ExtLogRecord.class.getMethod("getMdcCopy");
    } catch (NoSuchMethodException ignored) {
      // ignored
    }

    MDC.clear();
    try {
      Map<String, String> expected = new HashMap<>(applicationValues);
      expected.put("unrelated", "application");
      applicationValues.forEach(MDC::put);
      MDC.put("unrelated", "application");
      ExtLogRecord record = new ExtLogRecord(Level.INFO, "message", getClass().getName());
      if (snapshot) {
        record.copyMdc();
      }
      Span span = null;
      if (withSpan) {
        span =
            testing.runWithSpan(
                "test",
                () -> {
                  logger.logRaw(record);
                  return Span.current();
                });
      } else {
        logger.logRaw(record);
      }
      if (snapshot) {
        MDC.clear();
      }
      if (span != null && !applicationValues.containsKey(traceIdKey)) {
        expected.put(traceIdKey, span.getSpanContext().getTraceId());
        expected.put(spanIdKey, span.getSpanContext().getSpanId());
        expected.put(traceFlagsKey, span.getSpanContext().getTraceFlags().asHex());
      }
      assertThat(record.getMdc(traceIdKey)).isEqualTo(expected.get(traceIdKey));
      assertThat(record.getMdc(spanIdKey)).isEqualTo(expected.get(spanIdKey));
      assertThat(record.getMdc(traceFlagsKey)).isEqualTo(expected.get(traceFlagsKey));
      assertThat(record.getMdc("unrelated")).isEqualTo("application");
      if (!"trace_id".equals(traceIdKey)) {
        assertThat(record.getMdc("trace_id")).isNull();
      }
      if (!"span_id".equals(spanIdKey)) {
        assertThat(record.getMdc("span_id")).isNull();
      }
      if (!"trace_flags".equals(traceFlagsKey)) {
        assertThat(record.getMdc("trace_flags")).isNull();
      }
      if (getMdcCopy != null) {
        @SuppressWarnings("unchecked")
        Map<String, String> copiedMdc = (Map<String, String>) getMdcCopy.invoke(record);
        assertThat(copiedMdc).containsExactlyInAnyOrderEntriesOf(expected);
      }
    } finally {
      MDC.clear();
    }
  }

  @Test
  void nullTraceIdKeyPreservesApplicationValues() throws ReflectiveOperationException {
    Method putMdc;
    try {
      putMdc = ExtLogRecord.class.getMethod("putMdc", String.class, String.class);
    } catch (NoSuchMethodException ignored) {
      assumeTrue(false);
      return;
    }

    String traceIdKey =
        System.getProperty("otel.instrumentation.common.logging.trace-id-key", "trace_id");
    String spanIdKey =
        System.getProperty("otel.instrumentation.common.logging.span-id-key", "span_id");
    String traceFlagsKey =
        System.getProperty("otel.instrumentation.common.logging.trace-flags-key", "trace_flags");
    MDC.clear();
    try {
      ExtLogRecord record = new ExtLogRecord(Level.INFO, "message", getClass().getName());
      putMdc.invoke(record, traceIdKey, null);
      putMdc.invoke(record, spanIdKey, "application-span");

      Logger logger =
          LogContext.getLogContext().getLogger("nullTraceIdKeyPreservesApplicationValues");
      logger.setLevel(Level.INFO);
      testing.runWithSpan("test", () -> logger.logRaw(record));

      assertThat(record.getMdc(traceIdKey)).isNull();
      assertThat(record.getMdc(spanIdKey)).isEqualTo("application-span");
      assertThat(record.getMdc(traceFlagsKey)).isNull();

      Method getMdcCopy;
      try {
        getMdcCopy = ExtLogRecord.class.getMethod("getMdcCopy");
      } catch (NoSuchMethodException ignored) {
        return;
      }

      @SuppressWarnings("unchecked")
      Map<String, String> copiedMdc = (Map<String, String>) getMdcCopy.invoke(record);
      assertThat(copiedMdc).containsEntry(traceIdKey, null);
      assertThat(copiedMdc).containsEntry(spanIdKey, "application-span");
      assertThat(copiedMdc).doesNotContainKey(traceFlagsKey);
    } finally {
      MDC.clear();
    }
  }

  private static Stream<Arguments> traceCorrelationScenarios() {
    String traceIdKey =
        System.getProperty("otel.instrumentation.common.logging.trace-id-key", "trace_id");
    String spanIdKey =
        System.getProperty("otel.instrumentation.common.logging.span-id-key", "span_id");
    String traceFlagsKey =
        System.getProperty("otel.instrumentation.common.logging.trace-flags-key", "trace_flags");
    Map<String, String> completeApplicationTuple = new HashMap<>();
    completeApplicationTuple.put(traceIdKey, "application-trace");
    completeApplicationTuple.put(spanIdKey, "application-span");
    completeApplicationTuple.put(traceFlagsKey, "application-flags");
    Map<String, String> partialApplicationTuple = new HashMap<>();
    partialApplicationTuple.put(traceIdKey, "application-trace");
    partialApplicationTuple.put(spanIdKey, "application-span");
    Map<String, String> applicationTupleWithoutSpanId = new HashMap<>();
    applicationTupleWithoutSpanId.put(traceIdKey, "application-trace");
    applicationTupleWithoutSpanId.put(traceFlagsKey, "application-flags");
    Map<String, String> orphanedValues = new HashMap<>();
    orphanedValues.put(spanIdKey, "orphan-span");
    orphanedValues.put(traceFlagsKey, "orphan-flags");
    return Stream.of(
        argumentSet(
            "application tuple preserved with live MDC", completeApplicationTuple, true, false),
        argumentSet(
            "application tuple preserved with snapshot MDC", completeApplicationTuple, true, true),
        argumentSet(
            "missing application trace flags stay absent with live MDC",
            partialApplicationTuple,
            true,
            false),
        argumentSet(
            "missing application trace flags stay absent with snapshot MDC",
            partialApplicationTuple,
            true,
            true),
        argumentSet(
            "missing application span ID stays absent with live MDC",
            applicationTupleWithoutSpanId,
            true,
            false),
        argumentSet(
            "missing application span ID stays absent with snapshot MDC",
            applicationTupleWithoutSpanId,
            true,
            true),
        argumentSet(
            "captured span replaces orphaned values in live MDC", orphanedValues, true, false),
        argumentSet(
            "captured span replaces orphaned values in snapshot MDC", orphanedValues, true, true),
        argumentSet(
            "orphaned values stay without a span in live MDC", orphanedValues, false, false),
        argumentSet(
            "orphaned values stay without a span in snapshot MDC", orphanedValues, false, true));
  }
}
