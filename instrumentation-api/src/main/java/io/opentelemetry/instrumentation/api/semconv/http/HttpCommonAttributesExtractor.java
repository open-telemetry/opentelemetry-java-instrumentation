/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.semconv.http;

import static io.opentelemetry.instrumentation.api.internal.HttpConstants._OTHER;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD_ORIGINAL;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_NAME;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;

import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.semconv.network.NetworkAttributesGetter;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * Extractor of <a
 * href="https://github.com/open-telemetry/semantic-conventions/blob/v1.23.0/docs/http/http-spans.md#common-attributes">HTTP
 * attributes</a> that are common to client and server instrumentations.
 */
abstract class HttpCommonAttributesExtractor<
        REQUEST,
        RESPONSE,
        GETTER extends
            HttpCommonAttributesGetter<REQUEST, RESPONSE>
                & NetworkAttributesGetter<REQUEST, RESPONSE>>
    implements AttributesExtractor<REQUEST, RESPONSE> {

  final GETTER getter;
  private final CapturedHttpHeaders capturedRequestHeaders;
  private final CapturedHttpHeaders capturedResponseHeaders;
  private final Set<String> knownMethods;

  HttpCommonAttributesExtractor(
      GETTER getter,
      CapturedHttpHeaders capturedRequestHeaders,
      CapturedHttpHeaders capturedResponseHeaders,
      Set<String> knownMethods) {
    this.getter = getter;
    this.capturedRequestHeaders = capturedRequestHeaders;
    this.capturedResponseHeaders = capturedResponseHeaders;
    this.knownMethods = new HashSet<>(knownMethods);
  }

  @Override
  public void onStart(AttributesBuilder attributes, Context parentContext, REQUEST request) {
    String method = getter.getHttpRequestMethod(request);
    if (method == null || _OTHER.equals(method) || knownMethods.contains(method)) {
      attributes.put(HTTP_REQUEST_METHOD, method);
    } else {
      attributes.put(HTTP_REQUEST_METHOD, _OTHER);
      attributes.put(HTTP_REQUEST_METHOD_ORIGINAL, method);
    }

    if (capturedRequestHeaders.isEmpty()) {
      return;
    }
    if (capturedRequestHeaders.enumerateNames()) {
      for (String name :
          capturedRequestHeaders.matchingNames(getter.getHttpRequestHeaderNames(request))) {
        captureRequestHeader(attributes, request, name);
      }
    } else {
      for (String name : capturedRequestHeaders.exactNames()) {
        captureRequestHeader(attributes, request, name);
      }
    }
  }

  private void captureRequestHeader(AttributesBuilder attributes, REQUEST request, String name) {
    List<String> values = getter.getHttpRequestHeader(request, name);
    if (!values.isEmpty()) {
      attributes.put(capturedRequestHeaders.attributeKey(name), values);
    }
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      REQUEST request,
      @Nullable RESPONSE response,
      @Nullable Throwable error) {

    if (response != null) {
      Integer statusCode = getter.getHttpResponseStatusCode(request, response, error);
      if (statusCode != null && statusCode > 0) {
        attributes.put(HTTP_RESPONSE_STATUS_CODE, (long) statusCode);
      }

      captureResponseHeaders(attributes, request, response);
    }
    attributes.put(ERROR_TYPE, getter.getErrorType(request, response, error));

    String protocolName = lowercaseStr(getter.getNetworkProtocolName(request, response));
    String protocolVersion = lowercaseStr(getter.getNetworkProtocolVersion(request, response));

    if (protocolVersion != null) {
      if (!"http".equals(protocolName)) {
        attributes.put(NETWORK_PROTOCOL_NAME, protocolName);
      }
      attributes.put(NETWORK_PROTOCOL_VERSION, protocolVersion);
    }
  }

  private void captureResponseHeaders(
      AttributesBuilder attributes, REQUEST request, RESPONSE response) {
    if (capturedResponseHeaders.isEmpty()) {
      return;
    }
    if (capturedResponseHeaders.enumerateNames()) {
      for (String name :
          capturedResponseHeaders.matchingNames(
              getter.getHttpResponseHeaderNames(request, response))) {
        captureResponseHeader(attributes, request, response, name);
      }
    } else {
      for (String name : capturedResponseHeaders.exactNames()) {
        captureResponseHeader(attributes, request, response, name);
      }
    }
  }

  private void captureResponseHeader(
      AttributesBuilder attributes, REQUEST request, RESPONSE response, String name) {
    List<String> values = getter.getHttpResponseHeader(request, response, name);
    if (!values.isEmpty()) {
      attributes.put(capturedResponseHeaders.attributeKey(name), values);
    }
  }

  @Nullable
  static String firstHeaderValue(List<String> values) {
    return values.isEmpty() ? null : values.get(0);
  }

  @Nullable
  private static String lowercaseStr(@Nullable String str) {
    return str == null ? null : str.toLowerCase(Locale.ROOT);
  }
}
