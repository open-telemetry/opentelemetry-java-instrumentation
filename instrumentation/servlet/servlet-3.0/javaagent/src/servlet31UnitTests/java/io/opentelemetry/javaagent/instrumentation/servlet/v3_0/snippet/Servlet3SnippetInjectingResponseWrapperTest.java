/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0.snippet;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;

class Servlet3SnippetInjectingResponseWrapperTest {
  @Test
  void forwardsLongContentLength() {
    HttpServletResponse response = mock(HttpServletResponse.class);
    HttpServletResponse wrapper =
        new Servlet3SnippetInjectingResponseWrapper(response, "<script></script>");
    long length = (long) Integer.MAX_VALUE + 1;

    wrapper.setContentLengthLong(length);

    verify(response).setContentLengthLong(length);
    verify(response, never()).setContentLength(anyInt());
  }
}
