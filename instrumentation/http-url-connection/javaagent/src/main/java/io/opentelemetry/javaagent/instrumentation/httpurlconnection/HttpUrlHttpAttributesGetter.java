/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.httpurlconnection;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

import io.opentelemetry.instrumentation.api.internal.HttpConstants;
import io.opentelemetry.instrumentation.api.semconv.http.HttpClientAttributesGetter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import javax.annotation.Nullable;

class HttpUrlHttpAttributesGetter
    implements HttpClientAttributesGetter<HttpURLConnection, HttpUrlResponse> {

  @Override
  public String getHttpRequestMethod(HttpURLConnection connection) {
    return connection.getRequestMethod();
  }

  @Override
  public String getUrlFull(HttpURLConnection connection) {
    return connection.getURL().toExternalForm();
  }

  @Override
  public List<String> getHttpRequestHeader(HttpURLConnection connection, String name) {
    String value = connection.getRequestProperty(name);
    return value == null ? emptyList() : singletonList(value);
  }

  @Override
  public Integer getHttpResponseStatusCode(
      HttpURLConnection connection, HttpUrlResponse response, @Nullable Throwable error) {
    return response.statusCode;
  }

  @Override
  public List<String> getHttpResponseHeader(
      HttpURLConnection connection, HttpUrlResponse response, String name) {
    if (!response.headersAvailable) {
      return emptyList();
    }
    String value = connection.getHeaderField(name);
    return value == null ? emptyList() : singletonList(value);
  }

  @Override
  public String getNetworkProtocolName(
      HttpURLConnection connection, @Nullable HttpUrlResponse response) {
    // HttpURLConnection hardcodes the protocol name&version
    return "http";
  }

  @Override
  public String getNetworkProtocolVersion(
      HttpURLConnection connection, @Nullable HttpUrlResponse response) {
    // HttpURLConnection hardcodes the protocol name&version
    return "1.1";
  }

  @Override
  public String getServerAddress(HttpURLConnection connection) {
    return connection.getURL().getHost();
  }

  @Nullable
  @Override
  public Integer getServerPort(HttpURLConnection connection) {
    URL url = connection.getURL();
    return HttpConstants.portOrDefaultFromScheme(url.getPort(), url.getProtocol());
  }
}
