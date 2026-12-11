/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v4_0;

import io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0.AbstractVertxHttpAttributesGetter;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpConnection;
import io.vertx.core.http.HttpVersion;
import io.vertx.core.net.SocketAddress;
import javax.annotation.Nullable;

final class Vertx4HttpAttributesGetter extends AbstractVertxHttpAttributesGetter {

  @Override
  public String getUrlFull(HttpClientRequest request) {
    String uri = request.getURI();
    if (!isAbsolute(uri)) {
      uri = request.absoluteURI();
    }
    return uri;
  }

  private static boolean isAbsolute(String uri) {
    return uri.startsWith("http://") || uri.startsWith("https://");
  }

  @Override
  public String getHttpRequestMethod(HttpClientRequest request) {
    return request.getMethod().name();
  }

  @Override
  public String getNetworkProtocolName(
      HttpClientRequest request, @Nullable HttpClientResponse response) {
    return "http";
  }

  @Nullable
  @Override
  public String getNetworkProtocolVersion(
      HttpClientRequest request, @Nullable HttpClientResponse response) {
    HttpVersion version = request.version();
    if (version == null) {
      return null;
    }
    switch (version) {
      case HTTP_1_0:
        return "1.0";
      case HTTP_1_1:
        return "1.1";
      case HTTP_2:
        return "2";
    }
    return null;
  }

  @Nullable
  @Override
  public String getServerAddress(HttpClientRequest request) {
    return request.getHost();
  }

  @Override
  public Integer getServerPort(HttpClientRequest request) {
    return request.getPort();
  }

  @Nullable
  @Override
  public String getNetworkPeerAddress(
      HttpClientRequest request, @Nullable HttpClientResponse response) {
    SocketAddress socketAddress = getPeerAddress(request, response);
    return socketAddress == null ? null : socketAddress.hostAddress();
  }

  @Nullable
  @Override
  public Integer getNetworkPeerPort(
      HttpClientRequest request, @Nullable HttpClientResponse response) {
    SocketAddress socketAddress = getPeerAddress(request, response);
    return socketAddress == null ? null : socketAddress.port();
  }

  @Nullable
  private static SocketAddress getPeerAddress(
      HttpClientRequest request, @Nullable HttpClientResponse response) {
    if (response == null) {
      return null;
    }
    // response.netSocket() can replace application handlers on the response.
    HttpConnection connection = request.connection();
    return connection == null ? null : connection.remoteAddress();
  }
}
