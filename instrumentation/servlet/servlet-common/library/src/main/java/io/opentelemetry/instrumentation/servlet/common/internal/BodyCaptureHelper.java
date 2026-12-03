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
  private static final String REQUEST_BODY_STREAM_ATTRIBUTE = "otel.request.body.stream";

  /** Servlet attribute name used to mark whether the request body capture is enabled on request */
  public static final String REQUEST_BODY_MARKER_ATTRIBUTE = "otel.request.body.marker";

  private final ServletAccessor<REQUEST, ?> accessor;

  public BodyCaptureHelper(ServletAccessor<REQUEST, ?> accessor) {
    this.accessor = accessor;
  }

  protected abstract boolean isInputFinished(INPUT inputStream);

  protected abstract boolean isInputWrapped(INPUT inputStream);

  protected abstract INPUT wrapInput(INPUT inputStream, ByteBuffer buffer);

  /**
   * Checks whether the request is, or wraps, a request that captures its body. Requests can be
   * wrapped by other filters or frameworks, which hide our wrapper.
   */
  protected abstract boolean isRequestWrapped(REQUEST request);

  protected abstract REQUEST wrapRequest(REQUEST request, int maxBufferSize);

  public INPUT getInputStream(REQUEST request, INPUT inputStream, int maxBufferSize) {
    if (inputStream == null || isInputWrapped(inputStream) || isInputFinished(inputStream)) {
      // nothing to capture or already captured
      return inputStream;
    }

    // Only requests marked as eligible are buffered
    if (accessor.getRequestAttribute(request, REQUEST_BODY_MARKER_ATTRIBUTE) == null) {
      return inputStream;
    }

    Object buffer = accessor.getRequestAttribute(request, REQUEST_BODY_BUFFER_ATTRIBUTE);
    if (buffer instanceof ByteBuffer) {
      // The container returns the same stream when it is obtained again: keep capturing into the
      // same buffer. Any other stream is not captured, so a body read more than once is never
      // recorded twice or overwritten.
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
    // The request body only needs to be captured once, so we must wrap only once
    if (isRequestWrapped(request)) {
      return request;
    }
    return wrapRequest(request, maxBufferSize);
  }
}
