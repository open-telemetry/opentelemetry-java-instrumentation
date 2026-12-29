/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.sdk.autoconfigure.support.internal;

import static io.opentelemetry.semconv.incubating.ThreadIncubatingAttributes.THREAD_ID;
import static io.opentelemetry.semconv.incubating.ThreadIncubatingAttributes.THREAD_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import io.opentelemetry.context.Context;
import io.opentelemetry.sdk.trace.ReadWriteSpan;
import io.opentelemetry.sdk.trace.SpanProcessor;
import org.junit.jupiter.api.Test;

class ThreadDetailsSpanProcessorTest {

  private final ReadWriteSpan span = mock(ReadWriteSpan.class);

  private final SpanProcessor spanProcessor = new ThreadDetailsSpanProcessor();

  @Test
  void onStart() {
    assertThat(spanProcessor.isStartRequired()).isTrue();
  }

  @Test
  void setThreadAttributes() {
    Thread thread = Thread.currentThread();
    spanProcessor.onStart(Context.root(), span);

    verify(span).setAttribute(THREAD_ID, thread.getId());
    verify(span).setAttribute(THREAD_NAME, thread.getName());
    verifyNoMoreInteractions(span);
  }
}
