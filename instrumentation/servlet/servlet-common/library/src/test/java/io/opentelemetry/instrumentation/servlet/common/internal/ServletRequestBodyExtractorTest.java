/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.servlet.common.internal;

import static io.opentelemetry.instrumentation.servlet.common.internal.BodyCaptureConfig.createDefault;
import static io.opentelemetry.instrumentation.servlet.common.internal.BodyCaptureHelper.REQUEST_BODY_BUFFER_ATTRIBUTE;
import static io.opentelemetry.instrumentation.servlet.common.internal.BodyCaptureHelper.REQUEST_BODY_MARKER_ATTRIBUTE;
import static io.opentelemetry.instrumentation.servlet.common.internal.ServletRequestBodyExtractor.extractRequestBody;
import static io.opentelemetry.instrumentation.servlet.common.internal.ServletRequestBodyExtractor.getAndNormalizeMediaTypeFromContentTypeHeader;
import static io.opentelemetry.instrumentation.servlet.common.internal.ServletRequestBodyExtractor.getCharsetFromContentTypeHeader;
import static io.opentelemetry.instrumentation.servlet.common.internal.ServletRequestBodyExtractor.getRequestBodyValue;
import static io.opentelemetry.instrumentation.servlet.common.internal.ServletRequestBodyExtractor.shouldMarkRequestForBodyCapture;
import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ServletRequestBodyExtractorTest {

  private static final byte[] ISO_8859_1_BODY = "café".getBytes(ISO_8859_1);
  // default enabled config
  private static final BodyCaptureConfig CONFIG = createDefault().setEnabled(true);

  private final Object request = new Object();
  private final Map<String, Object> requestAttributes = new HashMap<>();
  private String requestContentType = null;
  private String requestCharacterEncoding = null;

  @SuppressWarnings("unchecked")
  private final ServletAccessor<Object, Object> accessor = mock(ServletAccessor.class);

  @BeforeEach
  void setUp() {
    when(accessor.getRequestAttribute(any(), anyString()))
        .thenAnswer(invocation -> requestAttributes.get(invocation.<String>getArgument(1)));
    doAnswer(
            invocation -> {
              String name = invocation.getArgument(1);
              Object value = invocation.getArgument(2);
              // same contract as ServletRequest#setAttribute: null removes the attribute
              if (value == null) {
                requestAttributes.remove(name);
              } else {
                requestAttributes.put(name, value);
              }
              return null;
            })
        .when(accessor)
        .setRequestAttribute(any(), anyString(), any());

    when(accessor.getRequestHeader(any(), eq("Content-Type")))
        .thenAnswer(invocation -> requestContentType);
    when(accessor.getRequestCharacterEncoding(any()))
        .thenAnswer(invocation -> requestCharacterEncoding);
  }

  @Test
  void noBodyAttribute() {
    assertThat(extractRequestBody(accessor, request)).isNull();
    assertThat(requestAttributes).isEmpty();
  }

  @Test
  void notABuffer() {
    requestAttributes.put(REQUEST_BODY_BUFFER_ATTRIBUTE, "body");
    requestAttributes.put(REQUEST_BODY_MARKER_ATTRIBUTE, true);

    assertThat(extractRequestBody(accessor, request)).isNull();
  }

  @Test
  void emptyBuffer() {
    ByteBuffer buffer = ByteBuffer.allocate(10);
    requestAttributes.put(REQUEST_BODY_BUFFER_ATTRIBUTE, buffer);
    requestAttributes.put(REQUEST_BODY_MARKER_ATTRIBUTE, true);

    assertThat(extractRequestBody(accessor, request)).isNull();

    // nothing captured yet, the body can still be read and extracted later
    assertThat(requestAttributes)
        .containsEntry(REQUEST_BODY_BUFFER_ATTRIBUTE, buffer)
        .containsEntry(REQUEST_BODY_MARKER_ATTRIBUTE, true);
  }

  @Test
  void bufferWithoutMarkerIsNotExtracted() {
    requestAttributes.put(REQUEST_BODY_BUFFER_ATTRIBUTE, bufferOf("abc".getBytes(UTF_8)));
    requestContentType = "text/plain; charset=UTF-8";

    assertThat(extractRequestBody(accessor, request)).isNull();
  }

  @Test
  void bodyExtractedOnce() {
    // body should be extracted only once
    ByteBuffer buffer = bufferOf("abc".getBytes(UTF_8));
    requestAttributes.put(REQUEST_BODY_BUFFER_ATTRIBUTE, buffer);
    requestAttributes.put(REQUEST_BODY_MARKER_ATTRIBUTE, true);
    requestContentType = "text/plain; charset=UTF-8";

    assertThat(extractRequestBody(accessor, request)).isEqualTo("abc");
    assertThat(extractRequestBody(accessor, request)).isNull();
    assertThat(requestAttributes).isEmpty();
  }

  @Test
  void withoutContentTypeNoCapture() {
    assertThat(shouldMarkRequestForBodyCapture(CONFIG, null, null)).isFalse();

    assertThat(getRequestBodyValue(bufferOf(ISO_8859_1_BODY), null)).isNull();
    assertThat(getRequestBodyValue(bufferOf("request-body".getBytes(UTF_8)), null)).isNull();
  }

  @Test
  void contentEncodingFiltering() {
    assertThat(shouldMarkRequestForBodyCapture(CONFIG, "text/plain", null)).isTrue();
    assertThat(shouldMarkRequestForBodyCapture(CONFIG, "text/plain", "identity")).isTrue();
    assertThat(shouldMarkRequestForBodyCapture(CONFIG, "text/plain", "gzip")).isFalse();
  }

  @Test
  void nonUtf8WithContentTypeWithEncoding() {
    String contentType = "text/plain; charset=ISO-8859-1";
    assertThat(shouldMarkRequestForBodyCapture(CONFIG, contentType, null)).isTrue();
    assertThat(getRequestBodyValue(bufferOf(ISO_8859_1_BODY), "text/plain; charset=ISO-8859-1"))
        .isEqualTo("café");
  }

  @ParameterizedTest
  @CsvSource(
      delimiterString = "|",
      value = {
        "text/plain; charset=ISO-8859-1|ISO-8859-1",
        "text/plain;charset=iso-8859-1|ISO-8859-1",
        "text/plain; charset=iso-8859-1 |ISO-8859-1",
        "text/plain; charset=\"ISO-8859-1\"|ISO-8859-1",
        "text/plain; charset=iso-8859-1; boundary=x|ISO-8859-1",
        "text/plain; charset=latin1|ISO-8859-1",
        "text/plain; charset=utf8|UTF-8",
        "text/plain; charset=UTF-8|UTF-8"
      })
  void charsetDecoding(String contentType, String expectedCharset) {
    Charset expected = Charset.forName(expectedCharset);
    assertThat(getCharsetFromContentTypeHeader(contentType)).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource(
      delimiterString = "|",
      value = {
        // only the charset parameter selects the charset, not a parameter whose name ends with it
        "text/plain; x-charset=ISO-8859-1; charset=UTF-8|UTF-8",
        "text/plain; charset=UTF-8; x-charset=ISO-8859-1|UTF-8",
        "text/plain; x-charset=ISO-8859-1|UTF-8",
        "text/plain; charsets=ISO-8859-1|UTF-8",
        // text that looks like a charset parameter inside a quoted value is not a parameter
        "text/plain; foo=\"a; charset=ISO-8859-1\"|UTF-8",
        // duplicated parameter is undefined, so we pick the last
        "text/plain; foo=\"a; charset=ISO-8859-1\"; charset=UTF-8|UTF-8",
        "text/plain; foo=\"a; charset=UTF-8\"; charset=ISO-8859-1|ISO-8859-1",
        // the real charset parameter is still found next to other parameters
        "text/plain; x-charset=UTF-8; charset=ISO-8859-1|ISO-8859-1",
        "text/plain; foo=\"a;b\"; charset=ISO-8859-1|ISO-8859-1"
      })
  void charsetParameterParsing(String contentType, String expectedCharset) {
    assertThat(getCharsetFromContentTypeHeader(contentType))
        .isEqualTo(Charset.forName(expectedCharset));
  }

  @Test
  void charsetLookalikeParameterDoesNotAffectDecoding() {
    byte[] utf8Body = "café".getBytes(UTF_8);

    // decoding with ISO-8859-1 would produce the mojibake "cafÃ©"
    assertThat(
            getRequestBodyValue(
                bufferOf(utf8Body), "text/plain; x-charset=ISO-8859-1; charset=UTF-8"))
        .isEqualTo("café");
    assertThat(
            getRequestBodyValue(
                bufferOf(utf8Body), "text/plain; foo=\"a; charset=ISO-8859-1\"; charset=UTF-8"))
        .isEqualTo("café");
  }

  @Test
  void containerCharacterEncodingTakesPrecedenceOverHeader() {
    // the container (or the application) overrides the charset of the header
    assertThat(bodyWithEncoding("text/plain; charset=ISO-8859-1", "UTF-8")).isEqualTo("café");
    // no charset in the header
    assertThat(bodyWithEncoding("text/plain", "UTF-8")).isEqualTo("café");
  }

  @Test
  void headerCharsetUsedWithoutContainerCharacterEncoding() {
    assertThat(bodyWithEncoding("text/plain; charset=UTF-8", null)).isEqualTo("café");
    // empty or unsupported encoding provided by the container
    assertThat(bodyWithEncoding("text/plain; charset=UTF-8", "")).isEqualTo("café");
    assertThat(bodyWithEncoding("text/plain; charset=UTF-8", "unknown-xyz")).isEqualTo("café");
    assertThat(bodyWithEncoding("text/plain", "unknown-xyz")).isEqualTo("café");
  }

  @Test
  void charsetNameProvidedByContainer() {
    byte[] iso = "café".getBytes(ISO_8859_1);
    // aliases are supported, the name is not normalized
    assertThat(getRequestBodyValue(bufferOf(iso), "text/plain", "latin1")).isEqualTo("café");
    assertThat(getRequestBodyValue(bufferOf("café".getBytes(UTF_8)), "text/plain", "utf8"))
        .isEqualTo("café");
    // a quoted name is not valid, the charset of the header is used
    assertThat(getRequestBodyValue(bufferOf(iso), "text/plain; charset=ISO-8859-1", "\"UTF-8\""))
        .isEqualTo("café");
  }

  @Test
  void statefulDecoderIsFlushed() {
    // a stateful decoder can retain the last character until flush
    Charset iscii = Charset.forName("x-ISCII91");
    assertThat(getRequestBodyValue(bufferOf("इ".getBytes(iscii)), "text/plain; charset=x-ISCII91"))
        .isEqualTo("इ");
    assertThat(getRequestBodyValue(bufferOf("Aइ".getBytes(iscii)), "text/plain; charset=x-ISCII91"))
        .isEqualTo("Aइ");
  }

  private String bodyWithEncoding(String contentType, String characterEncoding) {
    requestContentType = contentType;
    requestCharacterEncoding = characterEncoding;
    requestAttributes.put(REQUEST_BODY_MARKER_ATTRIBUTE, true);
    requestAttributes.put(REQUEST_BODY_BUFFER_ATTRIBUTE, bufferOf("café".getBytes(UTF_8)));
    return extractRequestBody(accessor, request);
  }

  @Test
  void unknownCharsetAssumedUtf8() {
    assertThat(getCharsetFromContentTypeHeader("text/plain; charset=unknown")).isEqualTo(UTF_8);
    assertThat(getRequestBodyValue(bufferOf("café".getBytes(UTF_8)), "text/plain; charset=unknown"))
        .isEqualTo("café");
  }

  @Test
  void truncatedUtf8() {
    ByteBuffer buffer = ByteBuffer.allocate(6);
    buffer.put("café".getBytes(UTF_8)).put((byte) 0xC3); // truncated UTF-8 sequence

    assertThat(shouldMarkRequestForBodyCapture(CONFIG, "text/plain", null)).isTrue();
    assertThat(getRequestBodyValue(buffer, "text/plain")).isEqualTo("café");
  }

  @Test
  void invalidByteInTheMiddleStopsDecoding() {
    ByteBuffer buffer = ByteBuffer.allocate(16);
    buffer.put("abc".getBytes(UTF_8)).put((byte) 0xFF).put("def".getBytes(UTF_8));

    assertThat(getRequestBodyValue(buffer, "text/plain")).isEqualTo("abc");
  }

  @Test
  void extractionLeavesLiveBufferWritable() throws IOException {
    // the body can be extracted while the application is still reading, the capture must not fail
    ByteBuffer buffer = ByteBuffer.allocate(16);
    InputStream input =
        new CaptureInputStream(new ByteArrayInputStream("defg".getBytes(UTF_8)), buffer);
    buffer.put("abc".getBytes(UTF_8));

    assertThat(getRequestBodyValue(buffer, "text/plain")).isEqualTo("abc");

    assertThat(input.read(new byte[4], 0, 4)).isEqualTo(4);
    assertThat(buffer.position()).isEqualTo(7);
  }

  @Test
  void invalidFirstByteIsNotCapturedAsEmptyBody() {
    ByteBuffer buffer = ByteBuffer.allocate(16);
    buffer.put((byte) 0xFF).put("abc".getBytes(UTF_8));

    assertThat(getRequestBodyValue(buffer, "text/plain")).isNull();
  }

  @Test
  void invalidByteAndTruncationKeepsTextBeforeFirstInvalidByte() {
    ByteBuffer buffer = ByteBuffer.allocate(16);
    buffer.put("café".getBytes(UTF_8)).put((byte) 0xFF).put("é".getBytes(UTF_8)).put((byte) 0xC3);

    assertThat(getRequestBodyValue(buffer, "text/plain")).isEqualTo("café");
  }

  @Test
  void noReplacementCharacterAdded() {
    ByteBuffer buffer = ByteBuffer.allocate(16);
    buffer.put("a".getBytes(UTF_8)).put((byte) 0xC3).put((byte) 0x28).put("b".getBytes(UTF_8));

    assertThat(getRequestBodyValue(buffer, "text/plain"))
        .isEqualTo("a")
        .doesNotContain(String.valueOf((char) 0xFFFD)) // unicode replacement character
        .doesNotContain("?");
  }

  @ParameterizedTest
  @CsvSource(
      delimiterString = "|",
      nullValues = {"null"},
      value = {
        // should be normalized to lower case for comparison
        "APPLICATION/JSON|application/json",
        // empty or invalid should be ignored
        "|null",
        " ;|null",
        " ; charset=UTF-8|null",
        // with or without charset and other parameters
        "text/plain|text/plain",
        "text/plain;|text/plain",
        "text/plain ;|text/plain",
        "text/plain; charset=ISO-8859-1|text/plain"
      })
  void mediaTypeNormalization(String contentType, @Nullable String expectedMediaType) {
    assertThat(getAndNormalizeMediaTypeFromContentTypeHeader(contentType))
        .isEqualTo(expectedMediaType);
  }

  @Test
  void mediaTypeNotAllowed() {
    ByteBuffer buffer = bufferOf("abc".getBytes(UTF_8));
    requestAttributes.put(REQUEST_BODY_BUFFER_ATTRIBUTE, buffer);
    requestContentType = "application/octet-stream";

    // media type filtering is only applied on request start
    assertThat(shouldMarkRequestForBodyCapture(CONFIG, requestContentType, null)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"multipart/form-data; boundary=xxx", "MULTIPART/MIXED", "multipart/x-foo"})
  void multipartNeverCaptured(String contentType) {
    BodyCaptureConfig config =
        BodyCaptureConfig.createDefault()
            .setEnabled(true)
            .setMediaTypes(IncludeExclude.builder().setIncluded("*/*", "multipart/*").build());

    assertThat(shouldMarkRequestForBodyCapture(config, contentType, null)).isFalse();
    // other media types are still captured with the same configuration
    assertThat(shouldMarkRequestForBodyCapture(config, "application/octet-stream", null)).isTrue();
  }

  @Test
  void formUrlEncodedNotCapturedByDefaultButCanBeEnabled() {
    String contentType = "application/x-www-form-urlencoded";
    assertThat(shouldMarkRequestForBodyCapture(CONFIG, contentType, null)).isFalse();

    BodyCaptureConfig config =
        BodyCaptureConfig.createDefault()
            .setEnabled(true)
            .setMediaTypes(IncludeExclude.builder().setIncluded(contentType).build());
    assertThat(shouldMarkRequestForBodyCapture(config, contentType, null)).isTrue();
  }

  @Test
  void mediaTypeNotAllowedByConfiguration() {
    BodyCaptureConfig config =
        createDefault()
            .setEnabled(true)
            .setMediaTypes(IncludeExclude.builder().setIncluded("text/*").build());

    // media type filtering is only applied on request start
    assertThat(shouldMarkRequestForBodyCapture(config, "application/json", null)).isFalse();
  }

  private static ByteBuffer bufferOf(byte[] bytes) {
    ByteBuffer buffer = ByteBuffer.allocate(bytes.length);
    buffer.put(bytes);
    return buffer;
  }
}
