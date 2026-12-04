/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3.internal;

import static java.util.Collections.emptyList;

import io.opentelemetry.instrumentation.api.internal.HttpConstants;
import io.opentelemetry.instrumentation.api.semconv.http.HttpClientAttributesGetter;
import io.opentelemetry.instrumentation.api.semconv.http.HttpErrorType;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public class WebClientHttpAttributesGetter
    implements HttpClientAttributesGetter<ClientRequest, WebClientResponse> {
  @Override
  public String getUrlFull(ClientRequest request) {
    return request.url().toString();
  }

  @Override
  public String getHttpRequestMethod(ClientRequest request) {
    return request.method().name();
  }

  @Override
  public List<String> getHttpRequestHeader(ClientRequest request, String name) {
    return HeaderUtil.getHeader(request.headers(), name);
  }

  @Override
  public Collection<String> getHttpRequestHeaderNames(ClientRequest request) {
    return HeaderUtil.getKeys(request.headers());
  }

  @Override
  @Nullable
  public Integer getHttpResponseStatusCode(
      ClientRequest request, WebClientResponse response, @Nullable Throwable error) {
    ClientResponse clientResponse = response.response();
    return clientResponse == null ? null : StatusCodes.get(clientResponse);
  }

  @Override
  public List<String> getHttpResponseHeader(
      ClientRequest request, WebClientResponse response, String name) {
    ClientResponse clientResponse = response.response();
    return clientResponse == null ? emptyList() : clientResponse.headers().header(name);
  }

  @Override
  public Collection<String> getHttpResponseHeaderNames(
      ClientRequest request, WebClientResponse response) {
    ClientResponse clientResponse = response.response();
    return clientResponse == null
        ? emptyList()
        : HeaderUtil.getKeys(clientResponse.headers().asHttpHeaders());
  }

  @Nullable
  @Override
  public String getServerAddress(ClientRequest request) {
    return request.url().getHost();
  }

  @Nullable
  @Override
  public Integer getServerPort(ClientRequest request) {
    URI url = request.url();
    return HttpConstants.portOrDefaultFromScheme(url.getPort(), url.getScheme());
  }

  @Nullable
  @Override
  public String getErrorType(
      ClientRequest request, @Nullable WebClientResponse response, @Nullable Throwable error) {
    if (response != null && response.response() == null && error == null) {
      return response.isNoResponse() ? "no_response" : "cancelled";
    }
    return HttpErrorType.forClient(this, request, response, error);
  }
}
