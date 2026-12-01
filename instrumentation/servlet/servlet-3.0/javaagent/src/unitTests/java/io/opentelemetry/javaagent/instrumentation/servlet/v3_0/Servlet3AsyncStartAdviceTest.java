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
  void balancesDepthWithoutAttachingListenerOnFailure() {
    HttpServletRequest request = mock(HttpServletRequest.class);
    CallDepth callDepth = Servlet3AsyncStartAdvice.startAsyncEnter();

    Servlet3AsyncStartAdvice.startAsyncExit(
        request, callDepth, new IllegalStateException("async not supported"));

    int depth = callDepth.getAndIncrement();
    callDepth.decrementAndGet();
    assertThat(depth).isZero();
    verifyNoInteractions(request);
  }

  @Test
  void nestedFailurePreservesOuterDepth() {
    HttpServletRequest request = mock(HttpServletRequest.class);
    CallDepth outer = Servlet3AsyncStartAdvice.startAsyncEnter();
    CallDepth inner = Servlet3AsyncStartAdvice.startAsyncEnter();

    Servlet3AsyncStartAdvice.startAsyncExit(
        request, inner, new IllegalStateException("async not supported"));

    assertThat(outer.decrementAndGet()).isZero();
    verifyNoInteractions(request);
  }
}
