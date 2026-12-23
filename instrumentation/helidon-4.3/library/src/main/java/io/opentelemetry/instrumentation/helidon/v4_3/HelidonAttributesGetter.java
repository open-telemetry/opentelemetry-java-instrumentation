/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.helidon.v4_3;

import static java.util.Collections.emptyList;

import io.helidon.http.Header;
import io.helidon.http.HeaderNames;
import io.helidon.http.Headers;
import io.helidon.webserver.http.ServerRequest;
import io.helidon.webserver.http.ServerResponse;
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerAttributesGetter;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;

class HelidonAttributesGetter implements HttpServerAttributesGetter<ServerRequest, ServerResponse> {

  @Override
  public String getHttpRequestMethod(ServerRequest req) {
    return req.prologue().method().text();
  }

  @Override
  public String getUrlScheme(ServerRequest req) {
    return req.requestedUri().scheme();
  }

  @Override
  public String getUrlPath(ServerRequest req) {
    return req.path().rawPath();
  }

  @Nullable
  @Override
  public String getUrlQuery(ServerRequest req) {
    // Helidon represents both an absent and an explicitly empty query as UriQuery.empty().
    String query = req.query().rawValue();
    return query.isEmpty() ? null : query;
  }

  @Override
  public List<String> getHttpRequestHeader(ServerRequest req, String name) {
    return req.headers().values(HeaderNames.create(name));
  }

  @Override
  public Collection<String> getHttpRequestHeaderNames(ServerRequest req) {
    return headerNames(req.headers());
  }

  @Override
  public Integer getHttpResponseStatusCode(
      ServerRequest req, ServerResponse res, @Nullable Throwable error) {
    return res.status().code();
  }

  @Override
  public List<String> getHttpResponseHeader(ServerRequest req, ServerResponse res, String name) {
    return res.headers().values(HeaderNames.create(name));
  }

  @Override
  public Collection<String> getHttpResponseHeaderNames(ServerRequest req, ServerResponse res) {
    return headerNames(res.headers());
  }

  // minimize memory overhead by not using streams
  private static Collection<String> headerNames(Headers headers) {
    if (headers.size() == 0) {
      return emptyList();
    }
    List<String> names = new ArrayList<>(headers.size());
    for (Header header : headers) {
      names.add(header.name());
    }
    return names;
  }

  @Override
  public String getNetworkProtocolName(ServerRequest req, @Nullable ServerResponse res) {
    return req.prologue().protocol();
  }

  @Override
  public String getNetworkProtocolVersion(ServerRequest req, @Nullable ServerResponse res) {
    return req.prologue().protocolVersion();
  }

  @Override
  @Nullable
  public SocketAddress getNetworkPeerSocketAddress(
      ServerRequest req, @Nullable ServerResponse res) {
    return req.remotePeer().address();
  }

  @Override
  @Nullable
  public SocketAddress getNetworkLocalSocketAddress(
      ServerRequest req, @Nullable ServerResponse res) {
    return req.localPeer().address();
  }
}
