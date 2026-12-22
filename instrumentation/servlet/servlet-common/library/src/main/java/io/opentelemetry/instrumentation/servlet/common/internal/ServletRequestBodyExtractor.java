/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.servlet.common.internal;

import static io.opentelemetry.instrumentation.servlet.common.internal.BodyCaptureHelper.REQUEST_BODY_BUFFER_ATTRIBUTE;
import static io.opentelemetry.instrumentation.servlet.common.internal.BodyCaptureHelper.REQUEST_BODY_MARKER_ATTRIBUTE;
import static io.opentelemetry.instrumentation.servlet.common.internal.BodyCaptureHelper.REQUEST_BODY_STREAM_ATTRIBUTE;
import static java.nio.charset.StandardCharsets.UTF_8;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.util.Locale;
import javax.annotation.Nullable;

/**
 * Exports the captured request body in the {@code http.request.body.content} span attribute. Known
 * limitations are documented in the servlet instrumentation README.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class ServletRequestBodyExtractor<REQUEST, RESPONSE>
    implements AttributesExtractor<
        ServletRequestContext<REQUEST>, ServletResponseContext<RESPONSE>> {

  /** Semconv attribute used to store request body in span */
  // TODO: replace this when available in semconv
  public static final AttributeKey<String> SPAN_BODY_ATTRIBUTE =
      AttributeKey.stringKey("http.request.body.content");

  private final ServletAccessor<REQUEST, RESPONSE> accessor;
  private final BodyCaptureConfig config;

  public ServletRequestBodyExtractor(
      ServletAccessor<REQUEST, RESPONSE> accessor, BodyCaptureConfig config) {
    this.accessor = accessor;
    this.config = config;
  }

  @Override
  public void onStart(
      AttributesBuilder attributes,
      Context parentContext,
      ServletRequestContext<REQUEST> requestServletRequestContext) {

    // the marker must be set before the request is wrapped, spans owned by the application server
    // are marked by the javaagent when the servlet starts
    REQUEST request = requestServletRequestContext.request();
    String contentType = accessor.getRequestHeader(request, "Content-Type");
    String contentEncoding = accessor.getRequestHeader(request, "Content-Encoding");
    if (!shouldMarkRequestForBodyCapture(config, contentType, contentEncoding)) {
      return;
    }
    accessor.setRequestAttribute(request, REQUEST_BODY_MARKER_ATTRIBUTE, true);
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      ServletRequestContext<REQUEST> requestServletRequestContext,
      @Nullable ServletResponseContext<RESPONSE> responseServletResponseContext,
      @Nullable Throwable error) {

    REQUEST request = requestServletRequestContext.request();

    String body = extractRequestBody(accessor, request);
    if (body != null) {
      attributes.put(SPAN_BODY_ATTRIBUTE, body);
    }
  }

  /**
   * Returns whether a request with the given headers should be marked for body capture.
   *
   * @param config capture configuration
   * @param contentType the Content-Type header, if any
   * @param contentEncoding the Content-Encoding header, if any
   * @return {@code true} if the request should be marked
   */
  public static boolean shouldMarkRequestForBodyCapture(
      BodyCaptureConfig config, @Nullable String contentType, @Nullable String contentEncoding) {
    if (!config.isEnabled()) {
      return false;
    }
    // encoded bodies are binary
    if (contentEncoding != null && !"identity".equalsIgnoreCase(contentEncoding)) {
      return false;
    }

    if (contentType == null) {
      // no capture without content type
      return false;
    }

    String mediaType = getAndNormalizeMediaTypeFromContentTypeHeader(contentType);
    if (null == mediaType) {
      return false;
    }
    if (mediaType.startsWith("multipart/")) {
      // multipart bodies can contain binary data
      return false;
    }
    return config.getMediaTypes().matches(mediaType);
  }

  /**
   * Extracts the request body and removes it with the marker from the request attributes. Returns
   * {@code null} and leaves the attributes untouched when nothing has been captured yet, as the
   * body might be read later.
   *
   * @param accessor servlet accessor
   * @param request servlet request
   * @return the request body, or {@code null} if none was captured
   */
  @Nullable
  public static <REQUEST, RESPONSE> String extractRequestBody(
      ServletAccessor<REQUEST, RESPONSE> accessor, REQUEST request) {

    if (accessor.getRequestAttribute(request, REQUEST_BODY_MARKER_ATTRIBUTE) == null) {
      // only requests with marker should be processed
      return null;
    }

    Object bodyAttribute = accessor.getRequestAttribute(request, REQUEST_BODY_BUFFER_ATTRIBUTE);
    if (!(bodyAttribute instanceof ByteBuffer) || isEmpty((ByteBuffer) bodyAttribute)) {
      // nothing captured yet, keep the marker and buffer for a later call
      return null;
    }

    String contentType = accessor.getRequestHeader(request, "Content-Type");
    // the container charset is the one used by the application, it wins over the header
    String charset = accessor.getRequestCharacterEncoding(request);
    String bodyValue = getRequestBodyValue((ByteBuffer) bodyAttribute, contentType, charset);

    // the body is only extracted once, and the buffer must no longer be written to
    accessor.setRequestAttribute(request, REQUEST_BODY_MARKER_ATTRIBUTE, null);
    accessor.setRequestAttribute(request, REQUEST_BODY_BUFFER_ATTRIBUTE, null);
    accessor.setRequestAttribute(request, REQUEST_BODY_STREAM_ATTRIBUTE, null);

    return bodyValue;
  }

  private static boolean isEmpty(ByteBuffer buffer) {
    // same monitor as the writes of the capture stream
    synchronized (buffer) {
      return buffer.position() == 0;
    }
  }

  /**
   * Decodes the request body using the charset of the Content-Type header. Returns {@code null} if
   * the body is empty or the content type is missing.
   *
   * @param buffer captured request body
   * @param contentType the Content-Type header, if any
   * @return the decoded body, or {@code null}
   */
  @Nullable
  public static String getRequestBodyValue(ByteBuffer buffer, @Nullable String contentType) {
    return getRequestBodyValue(buffer, contentType, null);
  }

  /**
   * Decodes the request body using the container charset, or the charset of the Content-Type header
   * when it is missing or unsupported. Returns {@code null} if the body is empty or the content
   * type is missing.
   *
   * @param buffer captured request body
   * @param contentType the Content-Type header, if any
   * @param charsetName charset name provided by the container, if any
   * @return the decoded body, or {@code null}
   */
  @Nullable
  public static String getRequestBodyValue(
      ByteBuffer buffer, @Nullable String contentType, @Nullable String charsetName) {
    if (contentType == null) {
      // no content type header provided
      return null;
    }

    Charset charset = getCharsetFromName(charsetName);
    if (charset == null) {
      charset = getCharsetFromContentTypeHeader(contentType);
    }
    CharsetDecoder decoder =
        charset
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);
    ByteBuffer captured;
    synchronized (buffer) {
      if (buffer.position() == 0) {
        return null;
      }
      // view of the bytes captured so far, the live buffer is left untouched
      captured = buffer.duplicate();
      captured.flip();
    }
    // captured bytes are never rewritten, no lock needed. Extra room is for chars emitted by
    // flush()
    CharBuffer text = CharBuffer.allocate(captured.remaining() + 2);
    // decoding stops at the first invalid byte sequence, keeping the text decoded so far
    if (decoder.decode(captured, text, true).isUnderflow()) {
      decoder.flush(text);
    }
    text.flip();
    return text.hasRemaining() ? text.toString() : null;
  }

  // package-protected for testing
  @Nullable
  static String getAndNormalizeMediaTypeFromContentTypeHeader(String contentType) {
    if (contentType == null || contentType.isEmpty()) {
      return null;
    }
    contentType = contentType.toLowerCase(Locale.ROOT);
    int semicolonIndex = contentType.indexOf(';');
    String mediaType = contentType;
    if (semicolonIndex != -1) {
      mediaType = contentType.substring(0, semicolonIndex);
    }
    mediaType = mediaType.trim();
    return mediaType.isEmpty() ? null : mediaType;
  }

  /**
   * Returns the charset with the given name, or {@code null} if missing, illegal or unsupported.
   */
  @Nullable
  private static Charset getCharsetFromName(@Nullable String name) {
    if (name == null || name.isEmpty()) {
      return null;
    }
    try {
      return Charset.forName(name);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  /**
   * Returns the charset of the first {@code charset} parameter of the content type, or UTF-8 when
   * it is missing or unknown. A {@code ;} in a quoted value is not a separator (RFC 9110, section
   * 5.6.6).
   */
  // package-protected for testing
  static Charset getCharsetFromContentTypeHeader(String contentType) {
    int length = contentType.length();
    int start = contentType.indexOf(';');
    while (start != -1 && start < length) {
      // find the end of the parameter, ignoring any ';' in a quoted value
      int end = start + 1;
      boolean quoted = false;
      while (end < length && (quoted || contentType.charAt(end) != ';')) {
        char c = contentType.charAt(end);
        if (c == '"') {
          quoted = !quoted;
        } else if (c == '\\' && quoted) {
          end++; // skip the escaped character
        }
        end++;
      }

      String parameter = contentType.substring(start + 1, Math.min(end, length));
      int separator = parameter.indexOf('=');
      if (separator != -1 && "charset".equalsIgnoreCase(parameter.substring(0, separator).trim())) {
        String name = parameter.substring(separator + 1).trim();
        if (name.length() >= 2 && name.startsWith("\"") && name.endsWith("\"")) {
          name = name.substring(1, name.length() - 1);
        }
        Charset charset = getCharsetFromName(name);
        return charset != null ? charset : UTF_8;
      }
      start = end;
    }
    return UTF_8;
  }
}
