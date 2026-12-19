/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.netty.v3_8.server;

import io.opentelemetry.instrumentation.api.semconv.http.HttpServerAttributesGetter;
import io.opentelemetry.javaagent.instrumentation.netty.v3_8.NettyRequest;
import java.net.SocketAddress;
import java.util.List;
import javax.annotation.Nullable;
import org.jboss.netty.handler.codec.http.HttpResponse;
import org.jboss.netty.handler.codec.http.HttpVersion;

final class NettyHttpServerAttributesGetter
    implements HttpServerAttributesGetter<NettyRequest, HttpResponse> {

  @Override
  public String getHttpRequestMethod(NettyRequest requestAndChannel) {
    return requestAndChannel.request().getMethod().getName();
  }

  @Override
  public List<String> getHttpRequestHeader(NettyRequest requestAndChannel, String name) {
    return requestAndChannel.request().headers().getAll(name);
  }

  @Override
  public Integer getHttpResponseStatusCode(
      NettyRequest requestAndChannel, HttpResponse response, @Nullable Throwable error) {
    return response.getStatus().getCode();
  }

  @Override
  public List<String> getHttpResponseHeader(
      NettyRequest requestAndChannel, HttpResponse response, String name) {
    return response.headers().getAll(name);
  }

  @Override
  public String getUrlScheme(NettyRequest requestAndChannel) {
    return requestAndChannel.scheme();
  }

  @Override
  public String getUrlPath(NettyRequest requestAndChannel) {
    String fullPath = requestAndChannel.request().getUri();
    int separatorPos = fullPath.indexOf('?');
    return separatorPos == -1 ? fullPath : fullPath.substring(0, separatorPos);
  }

  @Nullable
  @Override
  public String getUrlQuery(NettyRequest requestAndChannel) {
    String fullPath = requestAndChannel.request().getUri();
    int separatorPos = fullPath.indexOf('?');
    return separatorPos == -1 ? null : fullPath.substring(separatorPos + 1);
  }

  @Override
  public String getNetworkTransport(NettyRequest requestAndChannel, HttpResponse response) {
    return requestAndChannel.networkTransport();
  }

  @Override
  public String getNetworkProtocolName(
      NettyRequest requestAndChannel, @Nullable HttpResponse response) {
    return requestAndChannel.request().getProtocolVersion().getProtocolName();
  }

  @Override
  public String getNetworkProtocolVersion(
      NettyRequest requestAndChannel, @Nullable HttpResponse response) {
    HttpVersion version = requestAndChannel.request().getProtocolVersion();
    if (version.getMinorVersion() == 0) {
      return Integer.toString(version.getMajorVersion());
    }
    return version.getMajorVersion() + "." + version.getMinorVersion();
  }

  @Override
  @Nullable
  public SocketAddress getNetworkPeerSocketAddress(
      NettyRequest requestAndChannel, @Nullable HttpResponse response) {
    return requestAndChannel.remoteAddress();
  }

  @Nullable
  @Override
  public SocketAddress getNetworkLocalSocketAddress(
      NettyRequest requestAndChannel, @Nullable HttpResponse response) {
    return requestAndChannel.localAddress();
  }
}
