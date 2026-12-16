/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.servlet.v5_0.internal;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.instrumentation.servlet.common.internal.BodyCaptureHelper;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class Servlet5BodyCaptureRequestWrapperTest {

  @Test
  void wrapsRequest() {
    HttpServletRequest request = mock(HttpServletRequest.class);

    HttpServletRequest result = Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(request, 10);

    assertThat(result).isInstanceOf(Servlet5BodyCaptureRequestWrapper.class);
  }

  @Test
  void doesNotWrapTwice() {
    HttpServletRequest wrapper =
        Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(mock(HttpServletRequest.class), 10);

    assertThat(Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(wrapper, 10)).isSameAs(wrapper);
  }

  @Test
  void doesNotWrapWhenHiddenBehindOtherWrappers() {
    HttpServletRequest wrapper =
        Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(mock(HttpServletRequest.class), 10);
    HttpServletRequest applicationWrapper =
        new HttpServletRequestWrapper(new HttpServletRequestWrapper(wrapper));

    assertThat(Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(applicationWrapper, 10))
        .isSameAs(applicationWrapper);
  }

  @Test
  void wrapsOriginalRequestAgain() {
    // after an async dispatch the container gives the original request to the dispatched servlet
    HttpServletRequest original = mock(HttpServletRequest.class);
    Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(original, 10);

    HttpServletRequest result = Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(original, 10);

    assertThat(result).isInstanceOf(Servlet5BodyCaptureRequestWrapper.class);
  }

  @Test
  void wrapsRequestWrappedByOthers() {
    HttpServletRequest applicationWrapper =
        new HttpServletRequestWrapper(mock(HttpServletRequest.class));

    HttpServletRequest result =
        Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(applicationWrapper, 10);

    assertThat(result).isInstanceOf(Servlet5BodyCaptureRequestWrapper.class);
    assertThat(result).isNotSameAs(applicationWrapper);
  }

  @Test
  void inputStreamNotWrappedWhenRequestNotMarked() throws IOException {
    ServletInputStream input = mock(ServletInputStream.class);
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getInputStream()).thenReturn(input);
    when(request.getAttribute(BodyCaptureHelper.REQUEST_BODY_MARKER_ATTRIBUTE)).thenReturn(null);

    HttpServletRequest wrapper = Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(request, 10);

    assertThat(wrapper.getInputStream()).isSameAs(input);
  }

  @Test
  void inputStreamWrappedWhenRequestMarked() throws IOException {
    ServletInputStream input = mock(ServletInputStream.class);
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getInputStream()).thenReturn(input);
    when(request.getAttribute(BodyCaptureHelper.REQUEST_BODY_MARKER_ATTRIBUTE)).thenReturn(true);

    HttpServletRequest wrapper = Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(request, 10);

    assertThat(wrapper.getInputStream()).isNotSameAs(input);
  }

  @Test
  void inputStreamNotWrappedWhenMarkSupported() throws IOException {
    ServletInputStream input = mock(ServletInputStream.class);
    when(input.markSupported()).thenReturn(true);
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getInputStream()).thenReturn(input);
    when(request.getAttribute(BodyCaptureHelper.REQUEST_BODY_MARKER_ATTRIBUTE)).thenReturn(true);

    HttpServletRequest wrapper = Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(request, 10);

    assertThat(wrapper.getInputStream()).isSameAs(input);
  }

  @Test
  void captureStreamAcquiredSeveralTimes() throws IOException {
    ByteArrayInputStream bytes = new ByteArrayInputStream("abcdef".getBytes(UTF_8));
    ServletInputStream container =
        new ServletInputStream() {
          @Override
          public int read() {
            return bytes.read();
          }

          @Override
          public int read(byte[] b, int off, int len) {
            return bytes.read(b, off, len);
          }

          @Override
          public boolean isFinished() {
            return bytes.available() == 0;
          }

          @Override
          public boolean isReady() {
            return true;
          }

          @Override
          public void setReadListener(ReadListener readListener) {}
        };
    Map<String, Object> attributes = new HashMap<>();
    attributes.put(BodyCaptureHelper.REQUEST_BODY_MARKER_ATTRIBUTE, true);
    HttpServletRequest request = mock(HttpServletRequest.class);
    when(request.getInputStream()).thenReturn(container);
    when(request.getAttribute(anyString()))
        .thenAnswer(invocation -> attributes.get(invocation.<String>getArgument(0)));
    doAnswer(
            invocation -> {
              attributes.put(invocation.getArgument(0), invocation.getArgument(1));
              return null;
            })
        .when(request)
        .setAttribute(anyString(), any());
    HttpServletRequest wrapper = Servlet5BodyCaptureRequestWrapper.wrapIfNeeded(request, 10);

    // the container returns the same stream each time
    wrapper.getInputStream().read();
    wrapper.getInputStream().read();
    wrapper.getInputStream().read();

    ByteBuffer buffer =
        (ByteBuffer) attributes.get(BodyCaptureHelper.REQUEST_BODY_BUFFER_ATTRIBUTE);
    assertThat(UTF_8.decode((ByteBuffer) buffer.flip()).toString()).isEqualTo("abc");
  }
}
