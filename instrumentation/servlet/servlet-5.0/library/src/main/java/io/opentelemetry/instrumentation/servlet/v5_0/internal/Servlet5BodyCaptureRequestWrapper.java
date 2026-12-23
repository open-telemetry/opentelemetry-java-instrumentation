/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.servlet.v5_0.internal;

import io.opentelemetry.instrumentation.servlet.common.internal.BodyCaptureHelper;
import io.opentelemetry.instrumentation.servlet.common.internal.CaptureInputStream;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

/**
 * Captures the bytes of the request body that the application reads through {@link
 * #getInputStream()}. Known limitations are documented in the servlet instrumentation README.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public class Servlet5BodyCaptureRequestWrapper extends HttpServletRequestWrapper {

  private static final BodyCaptureHelper<HttpServletRequest, ServletInputStream> helper =
      new BodyCaptureHelper<HttpServletRequest, ServletInputStream>(Servlet5Accessor.INSTANCE) {
        @Override
        protected boolean isInputFinished(ServletInputStream inputStream) {
          return inputStream.isFinished();
        }

        @Override
        protected boolean isInputWrapped(ServletInputStream inputStream) {
          return inputStream instanceof ServletInputStreamWrapper;
        }

        @Override
        protected ServletInputStream wrapInput(ServletInputStream inputStream, ByteBuffer buffer) {
          return new ServletInputStreamWrapper(inputStream, buffer);
        }

        @Override
        protected boolean isRequestWrapped(HttpServletRequest request) {
          // our wrapper can be hidden behind other wrappers
          return request instanceof Servlet5BodyCaptureRequestWrapper
              || (request instanceof ServletRequestWrapper
                  && ((ServletRequestWrapper) request)
                      .isWrapperFor(Servlet5BodyCaptureRequestWrapper.class));
        }

        @Override
        protected HttpServletRequest wrapRequest(HttpServletRequest request, int maxBufferSize) {
          return new Servlet5BodyCaptureRequestWrapper(request, maxBufferSize);
        }
      };

  private static class ServletInputStreamWrapper extends ServletInputStream {

    private final ServletInputStream delegate;
    private final InputStream inputStream;

    private ServletInputStreamWrapper(ServletInputStream delegate, ByteBuffer buffer) {
      this.delegate = delegate;
      this.inputStream = new CaptureInputStream(delegate, buffer);
    }

    @Override
    public int read() throws IOException {
      return inputStream.read();
    }

    @Override
    public int read(byte[] b, int off, int len) throws IOException {
      return inputStream.read(b, off, len);
    }

    @Override
    public int available() throws IOException {
      return delegate.available();
    }

    @Override
    public void close() throws IOException {
      delegate.close();
    }

    @Override
    public boolean isFinished() {
      return delegate.isFinished();
    }

    @Override
    public boolean isReady() {
      return delegate.isReady();
    }

    @Override
    public void setReadListener(ReadListener readListener) {
      delegate.setReadListener(readListener);
    }
  }

  private final int maxBufferSize;

  /**
   * Wraps the given request.
   *
   * @param request the request to wrap
   * @param maxBufferSize the maximum number of bytes to capture
   * @throws IllegalArgumentException if the request is null
   */
  private Servlet5BodyCaptureRequestWrapper(HttpServletRequest request, int maxBufferSize) {
    super(request);
    this.maxBufferSize = maxBufferSize;
  }

  @Override
  public ServletInputStream getInputStream() throws IOException {
    ServletInputStream inputStream = super.getInputStream();
    if (inputStream != null && inputStream.markSupported()) {
      // wrapping a replayable stream would break mark and reset
      return inputStream;
    }
    return helper.getInputStream(this, inputStream, maxBufferSize);
  }

  public static HttpServletRequest wrapIfNeeded(HttpServletRequest request, int maxBufferSize) {
    return helper.wrapIfNeeded(request, maxBufferSize);
  }

  /**
   * Wraps the request only if it has been marked for body capture.
   *
   * @param request the request to wrap
   * @param maxBufferSize the maximum number of bytes to capture
   * @return the wrapped request, or the original one if it is not marked
   */
  public static HttpServletRequest wrapIfMarked(HttpServletRequest request, int maxBufferSize) {
    if (request.getAttribute(BodyCaptureHelper.REQUEST_BODY_MARKER_ATTRIBUTE) == null) {
      return request;
    }
    return wrapIfNeeded(request, maxBufferSize);
  }
}
