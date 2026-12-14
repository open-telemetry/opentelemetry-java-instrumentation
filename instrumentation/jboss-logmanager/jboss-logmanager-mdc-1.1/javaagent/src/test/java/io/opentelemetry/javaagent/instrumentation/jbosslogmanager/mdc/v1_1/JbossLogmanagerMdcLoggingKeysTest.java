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
import java.util.HashMap;
import java.util.Map;
import org.jboss.logmanager.ExtLogRecord;
import org.jboss.logmanager.Level;
import org.jboss.logmanager.LogContext;
import org.jboss.logmanager.Logger;
import org.jboss.logmanager.MDC;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class JbossLogmanagerMdcLoggingKeysTest {

  private static final String TRACE_ID = "custom_trace_id";
  private static final String SPAN_ID = "custom_span_id";
  private static final String TRACE_FLAGS = "custom_trace_flags";

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @CsvSource({"false, true", "false, false", "true, true", "true, false"})
  void applicationTraceIdPreservesTuple(boolean snapshot, boolean withSpanId)
      throws ReflectiveOperationException {
    Map<String, String> application = new HashMap<>();
    application.put(TRACE_ID, "application-trace");
    application.put(withSpanId ? SPAN_ID : TRACE_FLAGS, "application-value");
    assertCorrelation(snapshot, application, false);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void capturedSpanReplacesOrphanValues(boolean snapshot) throws ReflectiveOperationException {
    Map<String, String> application = new HashMap<>();
    application.put(SPAN_ID, "orphan-span");
    application.put(TRACE_FLAGS, "orphan-flags");
    assertCorrelation(snapshot, application, true);
  }

  private void assertCorrelation(boolean snapshot, Map<String, String> application, boolean useSpan)
      throws ReflectiveOperationException {
    Logger logger = LogContext.getLogContext().getLogger("customCorrelationValues");
    logger.setLevel(Level.INFO);
    MDC.clear();
    try {
      application.put("unrelated", "application");
      application.forEach(MDC::put);
      ExtLogRecord record = new ExtLogRecord(Level.INFO, "message", getClass().getName());
      if (snapshot) {
        record.copyMdc();
      }
      Span span =
          testing.runWithSpan(
              "test",
              () -> {
                logger.logRaw(record);
                return Span.current();
              });
      if (snapshot) {
        MDC.clear();
      }
      Map<String, String> expected = new HashMap<>(application);
      if (useSpan) {
        expected.put(TRACE_ID, span.getSpanContext().getTraceId());
        expected.put(SPAN_ID, span.getSpanContext().getSpanId());
        expected.put(TRACE_FLAGS, span.getSpanContext().getTraceFlags().asHex());
      }
      assertThat(record.getMdc(TRACE_ID)).isEqualTo(expected.get(TRACE_ID));
      assertThat(record.getMdc(SPAN_ID)).isEqualTo(expected.get(SPAN_ID));
      assertThat(record.getMdc(TRACE_FLAGS)).isEqualTo(expected.get(TRACE_FLAGS));
      assertThat(record.getMdc("unrelated")).isEqualTo("application");
      assertThat(record.getMdc("trace_id")).isNull();
      assertThat(record.getMdc("span_id")).isNull();
      assertThat(record.getMdc("trace_flags")).isNull();

      Method getMdcCopy;
      try {
        getMdcCopy = ExtLogRecord.class.getMethod("getMdcCopy");
      } catch (NoSuchMethodException ignored) {
        return;
      }
      @SuppressWarnings("unchecked")
      Map<String, String> copiedMdc = (Map<String, String>) getMdcCopy.invoke(record);
      assertThat(copiedMdc).containsExactlyInAnyOrderEntriesOf(expected);
    } finally {
      MDC.clear();
    }
  }
}
