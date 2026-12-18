/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.semconv.http;

import static io.opentelemetry.instrumentation.api.semconv.http.HeaderParsingHelper.getForwardedParameter;

import java.util.function.Function;
import javax.annotation.Nullable;

final class ForwardedUrlSchemeProvider<REQUEST> implements Function<REQUEST, String> {

  private final HttpServerAttributesGetter<REQUEST, ?> getter;

  ForwardedUrlSchemeProvider(HttpServerAttributesGetter<REQUEST, ?> getter) {
    this.getter = getter;
  }

  @Override
  @Nullable
  public String apply(REQUEST request) {
    // try Forwarded
    for (String forwarded : getter.getHttpRequestHeader(request, "forwarded")) {
      String proto = getForwardedParameter(forwarded, "proto");
      if (proto != null) {
        return proto;
      }
    }

    // try X-Forwarded-Proto
    for (String forwardedProto : getter.getHttpRequestHeader(request, "x-forwarded-proto")) {
      String proto = extractProto(forwardedProto, 0);
      if (proto != null) {
        return proto;
      }
    }

    return null;
  }

  @Nullable
  private static String extractProto(String forwarded, int start) {
    if (forwarded.length() == start) {
      return null;
    }
    if (forwarded.charAt(start) == '"') {
      return extractProto(forwarded, start + 1);
    }
    for (int i = start; i < forwarded.length(); i++) {
      char c = forwarded.charAt(i);
      if (c == ',' || c == ';' || c == '"') {
        if (i == start) { // empty string
          return null;
        }
        return forwarded.substring(start, i);
      }
    }
    return forwarded.substring(start);
  }
}
