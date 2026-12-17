/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.activejhttp.v6_0;

import io.activej.http.HttpHeader;
import io.activej.http.HttpHeaderValue;
import io.activej.http.HttpHeaders;
import io.activej.http.HttpRequest;
import io.activej.http.HttpResponse;
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerAttributesGetter;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

class ActivejHttpServerAttributesGetter
    implements HttpServerAttributesGetter<HttpRequest, HttpResponse> {

  @Override
  public String getHttpRequestMethod(HttpRequest request) {
    return request.getMethod().name();
  }

  @Override
  public List<String> getHttpRequestHeader(HttpRequest request, String name) {
    HttpHeader httpHeader = HttpHeaders.of(name);
    List<String> values = new ArrayList<>();
    for (Map.Entry<HttpHeader, HttpHeaderValue> entry : request.getHeaders()) {
      if (httpHeader.equals(entry.getKey())) {
        values.add(entry.getValue().toString());
      }
    }

    return values;
  }

  @Override
  public Integer getHttpResponseStatusCode(
      HttpRequest request, HttpResponse httpResponse, @Nullable Throwable error) {
    return httpResponse.getCode();
  }

  @Override
  public List<String> getHttpResponseHeader(
      HttpRequest request, HttpResponse httpResponse, String name) {
    HttpHeader httpHeader = HttpHeaders.of(name);
    List<String> values = new ArrayList<>();
    for (Map.Entry<HttpHeader, HttpHeaderValue> entry : httpResponse.getHeaders()) {
      if (httpHeader.equals(entry.getKey())) {
        values.add(entry.getValue().toString());
      }
    }

    return values;
  }

  @Override
  public String getUrlScheme(HttpRequest request) {
    return request.getProtocol().lowercase();
  }

  @Override
  public String getUrlPath(HttpRequest request) {
    return request.getPath();
  }

  @Override
  @Nullable
  public String getUrlQuery(HttpRequest request) {
    // getQuery() returns "" for both absent and empty queries.
    String query = request.getQuery();
    if (!query.isEmpty()) {
      return query;
    }
    // Unlike getPathAndQuery(), getFullUrl() keeps the '?' in a pathless absolute URL.
    String url = request.getFullUrl();
    int queryStart = url.indexOf('?');
    return queryStart >= 0 && url.lastIndexOf('#', queryStart) < 0 ? "" : null;
  }

  @Override
  @SuppressWarnings("UnnecessaryDefaultInEnumSwitch")
  @Nullable
  public String getNetworkProtocolName(HttpRequest request, @Nullable HttpResponse httpResponse) {
    return switch (request.getVersion()) {
      case HTTP_0_9, HTTP_1_0, HTTP_1_1, HTTP_2_0 -> "http";
      default -> null;
    };
  }

  @Override
  @SuppressWarnings("UnnecessaryDefaultInEnumSwitch")
  @Nullable
  public String getNetworkProtocolVersion(
      HttpRequest request, @Nullable HttpResponse httpResponse) {
    return switch (request.getVersion()) {
      case HTTP_0_9 -> "0.9";
      case HTTP_1_0 -> "1.0";
      case HTTP_1_1 -> "1.1";
      case HTTP_2_0 -> "2";
      default -> null;
    };
  }

  @Nullable
  @Override
  public String getNetworkPeerAddress(HttpRequest request, @Nullable HttpResponse httpResponse) {
    InetAddress remoteAddress = request.getConnection().getRemoteAddress();
    return remoteAddress != null ? remoteAddress.getHostAddress() : null;
  }
}
