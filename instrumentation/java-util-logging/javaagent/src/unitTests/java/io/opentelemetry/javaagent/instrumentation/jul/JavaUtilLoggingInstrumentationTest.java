/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jul;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import application.java.util.logging.Logger;
import io.opentelemetry.api.logs.LoggerProvider;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.junit.jupiter.api.Test;

class JavaUtilLoggingInstrumentationTest {

  @Test
  void restoresCallDepthWhenCaptureThrows() {
    Logger logger = mock(Logger.class);
    LogRecord record = mock(LogRecord.class);
    RuntimeException failure = new RuntimeException("failure");
    when(record.getLevel()).thenThrow(failure);

    assertThatThrownBy(() -> JavaUtilLoggingInstrumentation.LogAdvice.methodEnter(logger, record))
        .isSameAs(failure);
    JavaUtilLoggingInstrumentation.LogAdvice.methodExit(null);

    CallDepth callDepth = CallDepth.forClass(LoggerProvider.class);
    assertThat(callDepth.getAndIncrement()).isZero();
    assertThat(callDepth.decrementAndGet()).isZero();

    CallDepth nextCall =
        JavaUtilLoggingInstrumentation.LogAdvice.methodEnter(
            logger, new LogRecord(Level.INFO, "next"));
    JavaUtilLoggingInstrumentation.LogAdvice.methodExit(nextCall);
    verify(logger).isLoggable(Level.INFO);
  }

  @Test
  void nestedLoggingPreservesOuterCallDepth() {
    Logger logger = mock(Logger.class);
    LogRecord record = mock(LogRecord.class);
    CallDepth callDepth = CallDepth.forClass(LoggerProvider.class);
    assertThat(callDepth.getAndIncrement()).isZero();
    try {
      CallDepth nested = JavaUtilLoggingInstrumentation.LogAdvice.methodEnter(logger, record);
      JavaUtilLoggingInstrumentation.LogAdvice.methodExit(nested);
      verifyNoInteractions(logger, record);
    } finally {
      assertThat(callDepth.decrementAndGet()).isZero();
    }
  }
}
