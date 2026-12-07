/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jbosslogmanager.mdc.v1_1;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.lang.reflect.Method;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import javax.annotation.Nullable;
import org.jboss.logmanager.ExtLogRecord;
import org.jboss.logmanager.Level;
import org.jboss.logmanager.LogContext;
import org.jboss.logmanager.Logger;
import org.jboss.logmanager.MDC;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
  @ValueSource(strings = {"trace_id", "span_id", "trace_flags"})
  void existingLiveCorrelationIsNotMixedWithSpan(String existingKey)
      throws ReflectiveOperationException {
    Logger logger = LogContext.getLogContext().getLogger("existingLiveCorrelation");
    LinkedList<ExtLogRecord> logRecords = new LinkedList<>();
    LogHandler handler = new LogHandler(logRecords);
    logger.setLevel(Level.INFO);
    logger.addHandler(handler);
    try {
      Span span =
          testing.runWithSpan(
              "test",
              () -> {
                logger.info("log message");
                return Span.current();
              });
      ExtLogRecord record = logRecords.get(0);
      MDC.put(existingKey, "application-value");
      for (String key : new String[] {"trace_id", "span_id", "trace_flags"}) {
        assertThat(record.getMdc(key))
            .isEqualTo(key.equals(existingKey) ? "application-value" : null);
      }
      MDC.remove(existingKey);
      assertThat(record.getMdc("trace_id")).isEqualTo(span.getSpanContext().getTraceId());
      assertThat(record.getMdc("span_id")).isEqualTo(span.getSpanContext().getSpanId());
      assertThat(record.getMdc("trace_flags"))
          .isEqualTo(span.getSpanContext().getTraceFlags().asHex());
      MDC.put(existingKey, "application-value");
      Map<String, String> copy = getMdcCopy(record);
      if (copy != null) {
        assertThat(copy).containsEntry(existingKey, "application-value");
        for (String key : new String[] {"trace_id", "span_id", "trace_flags"}) {
          if (!key.equals(existingKey)) {
            assertThat(copy).doesNotContainKey(key);
          }
        }
      }
    } finally {
      MDC.remove(existingKey);
      logger.removeHandler(handler);
    }
  }

  @Test
  void liveLookupDoesNotConvertUnrelatedMdc() throws ReflectiveOperationException {
    Method putObject;
    Method removeObject;
    try {
      putObject = MDC.class.getMethod("putObject", String.class, Object.class);
      removeObject = MDC.class.getMethod("removeObject", String.class);
    } catch (NoSuchMethodException ignored) {
      return;
    }
    Logger logger = LogContext.getLogContext().getLogger("liveLookupDoesNotConvertUnrelatedMdc");
    LinkedList<ExtLogRecord> logRecords = new LinkedList<>();
    LogHandler handler = new LogHandler(logRecords);
    logger.setLevel(Level.INFO);
    logger.addHandler(handler);
    try {
      Span span =
          testing.runWithSpan(
              "test",
              () -> {
                logger.info("log message");
                return Span.current();
              });
      putObject.invoke(
          null,
          "unrelated",
          new Object() {
            @Override
            public String toString() {
              throw new IllegalStateException("unexpected conversion");
            }
          });
      ExtLogRecord record = logRecords.get(0);
      assertThat(record.getMdc("trace_id")).isEqualTo(span.getSpanContext().getTraceId());
      assertThat(record.getMdc("span_id")).isEqualTo(span.getSpanContext().getSpanId());
      assertThat(record.getMdc("trace_flags"))
          .isEqualTo(span.getSpanContext().getTraceFlags().asHex());
    } finally {
      removeObject.invoke(null, "unrelated");
      logger.removeHandler(handler);
    }
  }

  @Test
  void invalidSpanDoesNotInspectOtherCorrelationKeys() throws ReflectiveOperationException {
    Method putObject;
    Method removeObject;
    try {
      putObject = MDC.class.getMethod("putObject", String.class, Object.class);
      removeObject = MDC.class.getMethod("removeObject", String.class);
    } catch (NoSuchMethodException ignored) {
      return;
    }
    Logger logger = LogContext.getLogContext().getLogger("invalidSpanDoesNotInspectOtherKeys");
    LinkedList<ExtLogRecord> logRecords = new LinkedList<>();
    LogHandler handler = new LogHandler(logRecords);
    logger.setLevel(Level.INFO);
    logger.addHandler(handler);
    AtomicInteger conversions = new AtomicInteger();
    try {
      logger.info("log message");
      putObject.invoke(
          null,
          "span_id",
          new Object() {
            @Override
            public String toString() {
              conversions.incrementAndGet();
              return "application-value";
            }
          });
      assertThat(logRecords.get(0).getMdc("trace_id")).isNull();
      assertThat(conversions).hasValue(0);
    } finally {
      removeObject.invoke(null, "span_id");
      logger.removeHandler(handler);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"trace_id", "span_id", "trace_flags"})
  void existingCapturedCorrelationIsNotMixedWithSpan(String existingKey)
      throws ReflectiveOperationException {
    Logger logger = LogContext.getLogContext().getLogger("existingCapturedCorrelation");
    LinkedList<ExtLogRecord> logRecords = new LinkedList<>();
    LogHandler handler = new LogHandler(logRecords);
    logger.setLevel(Level.INFO);
    logger.addHandler(handler);
    try {
      MDC.put(existingKey, "application-value");
      MDC.put("custom", "custom-value");
      testing.runWithSpan(
          "test",
          () -> {
            logger.info("log message");
            logRecords.get(0).copyMdc();
          });
      MDC.remove(existingKey);
      MDC.remove("custom");

      ExtLogRecord record = logRecords.get(0);
      Map<String, String> copy = getMdcCopy(record);
      for (String key : new String[] {"trace_id", "span_id", "trace_flags"}) {
        String expected = key.equals(existingKey) ? "application-value" : null;
        assertThat(record.getMdc(key)).isEqualTo(expected);
        if (copy != null) {
          assertThat(copy.get(key)).isEqualTo(expected);
        }
      }
      assertThat(record.getMdc("custom")).isEqualTo("custom-value");
      if (copy != null) {
        assertThat(copy.get("custom")).isEqualTo("custom-value");
      }
    } finally {
      MDC.remove(existingKey);
      MDC.remove("custom");
      logger.removeHandler(handler);
    }
  }

  @Test
  void capturedMdcDoesNotUseLaterThreadMdc() throws ReflectiveOperationException {
    Logger logger = LogContext.getLogContext().getLogger("capturedMdcDoesNotUseLaterThreadMdc");
    LinkedList<ExtLogRecord> logRecords = new LinkedList<>();
    LogHandler handler = new LogHandler(logRecords);
    logger.setLevel(Level.INFO);
    logger.addHandler(handler);
    try {
      Span span =
          testing.runWithSpan(
              "test",
              () -> {
                logger.info("log message");
                logRecords.get(0).copyMdc();
                return Span.current();
              });
      MDC.put("trace_id", "later-value");
      ExtLogRecord record = logRecords.get(0);
      assertThat(record.getMdc("trace_id")).isEqualTo(span.getSpanContext().getTraceId());
      assertThat(record.getMdc("span_id")).isEqualTo(span.getSpanContext().getSpanId());
      assertThat(record.getMdc("trace_flags"))
          .isEqualTo(span.getSpanContext().getTraceFlags().asHex());
      Map<String, String> copy = getMdcCopy(record);
      if (copy != null) {
        assertThat(copy.get("trace_id")).isEqualTo(span.getSpanContext().getTraceId());
        assertThat(copy.get("span_id")).isEqualTo(span.getSpanContext().getSpanId());
        assertThat(copy.get("trace_flags"))
            .isEqualTo(span.getSpanContext().getTraceFlags().asHex());
      }
    } finally {
      MDC.remove("trace_id");
      logger.removeHandler(handler);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"trace_id", "span_id", "trace_flags"})
  void nullValuedCapturedKeySuppressesCorrelation(String existingKey)
      throws ReflectiveOperationException {
    Method putMdc;
    try {
      putMdc = ExtLogRecord.class.getMethod("putMdc", String.class, String.class);
    } catch (NoSuchMethodException ignored) {
      // putMdc is not available in the minimum supported version.
      return;
    }
    Logger logger = LogContext.getLogContext().getLogger("nullValuedCapturedKey");
    LinkedList<ExtLogRecord> logRecords = new LinkedList<>();
    LogHandler handler = new LogHandler(logRecords);
    logger.setLevel(Level.INFO);
    logger.addHandler(handler);
    try {
      testing.runWithSpan("test", () -> logger.info("log message"));
      ExtLogRecord record = logRecords.get(0);
      putMdc.invoke(record, existingKey, null);
      Map<String, String> copy = getMdcCopy(record);
      if (copy != null) {
        assertThat(copy).containsEntry(existingKey, null);
      }
      for (String key : new String[] {"trace_id", "span_id", "trace_flags"}) {
        assertThat(record.getMdc(key)).isNull();
        if (copy != null && !key.equals(existingKey)) {
          assertThat(copy).doesNotContainKey(key);
        }
      }
    } finally {
      logger.removeHandler(handler);
    }
  }

  @Nullable
  private static Map<String, String> getMdcCopy(ExtLogRecord record)
      throws ReflectiveOperationException {
    Method method;
    try {
      method = record.getClass().getMethod("getMdcCopy");
    } catch (NoSuchMethodException ignored) {
      return null;
    }
    @SuppressWarnings("unchecked")
    Map<String, String> copy = (Map<String, String>) method.invoke(record);
    return copy;
  }
}
