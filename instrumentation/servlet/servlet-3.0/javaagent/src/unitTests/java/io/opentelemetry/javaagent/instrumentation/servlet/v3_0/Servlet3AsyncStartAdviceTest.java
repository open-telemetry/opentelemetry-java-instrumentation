/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import io.opentelemetry.javaagent.bootstrap.CallDepth;
import javax.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;

class Servlet3AsyncStartAdviceTest {

  @Test
  void failedStartDoesNotAttachListenerAndRestoresCallDepth() {
    HttpServletRequest request = mock(HttpServletRequest.class);
    CallDepth callDepth = Servlet3AsyncStartAdvice.startAsyncEnter();

    Servlet3AsyncStartAdvice.startAsyncExit(
        request, callDepth, new IllegalStateException("Async is unavailable"));

    verifyNoInteractions(request);
    assertThat(callDepth.getAndIncrement()).isZero();
    assertThat(callDepth.decrementAndGet()).isZero();
  }

  @Test
  void nestedFailurePreservesOuterCallDepth() {
    HttpServletRequest request = mock(HttpServletRequest.class);
    CallDepth outer = Servlet3AsyncStartAdvice.startAsyncEnter();
    CallDepth nested = Servlet3AsyncStartAdvice.startAsyncEnter();
    IllegalStateException failure = new IllegalStateException("Async is unavailable");

    Servlet3AsyncStartAdvice.startAsyncExit(request, nested, failure);
    assertThat(outer.getAndIncrement()).isEqualTo(1);
    assertThat(outer.decrementAndGet()).isEqualTo(1);
    Servlet3AsyncStartAdvice.startAsyncExit(request, outer, failure);

    verifyNoInteractions(request);
    assertThat(outer.getAndIncrement()).isZero();
    assertThat(outer.decrementAndGet()).isZero();
  }
}
