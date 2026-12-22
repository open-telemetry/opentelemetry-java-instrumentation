/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.servlet.common.internal;

import java.nio.ByteBuffer;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public abstract class BodyCaptureHelper<REQUEST, INPUT> {

  /** Servlet attribute name used to store the request body. */
  public static final String REQUEST_BODY_BUFFER_ATTRIBUTE = "otel.request.body.buffer";

  /** Servlet attribute name used to store the container stream whose body is captured. */
  public static final String REQUEST_BODY_STREAM_ATTRIBUTE = "otel.request.body.stream";

  /** Servlet attribute name used to mark whether the request body capture is enabled on request */
  public static final String REQUEST_BODY_MARKER_ATTRIBUTE = "otel.request.body.marker";

  private final ServletAccessor<REQUEST, ?> accessor;

  public BodyCaptureHelper(ServletAccessor<REQUEST, ?> accessor) {
    this.accessor = accessor;
  }

  protected abstract boolean isInputFinished(INPUT inputStream);

  protected abstract boolean isInputWrapped(INPUT inputStream);

  protected abstract INPUT wrapInput(INPUT inputStream, ByteBuffer buffer);

  /** Checks whether the request is, or wraps, a request that captures its body. */
  protected abstract boolean isRequestWrapped(REQUEST request);

  protected abstract REQUEST wrapRequest(REQUEST request, int maxBufferSize);

  public INPUT getInputStream(REQUEST request, INPUT inputStream, int maxBufferSize) {
    if (inputStream == null || isInputWrapped(inputStream) || isInputFinished(inputStream)) {
      return inputStream;
    }

    // only marked requests are buffered
    if (accessor.getRequestAttribute(request, REQUEST_BODY_MARKER_ATTRIBUTE) == null) {
      return inputStream;
    }

    Object buffer = accessor.getRequestAttribute(request, REQUEST_BODY_BUFFER_ATTRIBUTE);
    if (buffer instanceof ByteBuffer) {
      // the container returns the same stream when obtained again, any other stream is not
      // captured so the body is never recorded twice
      boolean sameStream =
          accessor.getRequestAttribute(request, REQUEST_BODY_STREAM_ATTRIBUTE) == inputStream;
      return sameStream ? wrapInput(inputStream, (ByteBuffer) buffer) : inputStream;
    }

    ByteBuffer newBuffer = ByteBuffer.allocate(maxBufferSize);
    accessor.setRequestAttribute(request, REQUEST_BODY_BUFFER_ATTRIBUTE, newBuffer);
    accessor.setRequestAttribute(request, REQUEST_BODY_STREAM_ATTRIBUTE, inputStream);
    return wrapInput(inputStream, newBuffer);
  }

  public REQUEST wrapIfNeeded(REQUEST request, int maxBufferSize) {
    if (isRequestWrapped(request)) {
      return request;
    }
    return wrapRequest(request, maxBufferSize);
  }
}
