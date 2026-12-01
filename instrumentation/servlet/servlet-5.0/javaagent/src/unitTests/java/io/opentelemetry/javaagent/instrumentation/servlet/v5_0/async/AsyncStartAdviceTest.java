/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.async;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.opentelemetry.javaagent.bootstrap.CallDepth;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AsyncStartAdviceTest {
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void genericWrapperBalancesNestedCallDepth(boolean failed) {
    ServletRequest request = new ServletRequestWrapper(mock(ServletRequest.class));
    HttpServletRequest nestedRequest = mock(HttpServletRequest.class);
    Throwable failure = failed ? new IllegalStateException("Async is not supported") : null;
    CallDepth outerDepth = AsyncStartAdvice.startAsyncEnter();
    CallDepth innerDepth = AsyncStartAdvice.startAsyncEnter();

    AsyncStartAdvice.startAsyncExit(failure, nestedRequest, innerDepth);
    AsyncStartAdvice.startAsyncExit(failure, request, outerDepth);

    int depth = outerDepth.getAndIncrement();
    outerDepth.decrementAndGet();
    assertThat(depth).isZero();
  }
}
