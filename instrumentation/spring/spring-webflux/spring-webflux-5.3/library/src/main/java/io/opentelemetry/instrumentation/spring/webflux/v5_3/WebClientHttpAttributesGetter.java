/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3;

import static java.util.Collections.emptyList;

import io.opentelemetry.instrumentation.api.incubator.semconv.http.HttpClientExperimentalAttributesGetter;
import io.opentelemetry.instrumentation.api.internal.HttpConstants;
import io.opentelemetry.instrumentation.api.semconv.http.HttpErrorType;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.internal.HeaderUtil;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.internal.WebClientTracingFilter.ProtocolVersionGetter;
import java.net.URI;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;

final class WebClientHttpAttributesGetter
    implements HttpClientExperimentalAttributesGetter<ClientRequest, WebClientResponse> {
  private final ProtocolVersionGetter protocolVersion;

  WebClientHttpAttributesGetter(ProtocolVersionGetter protocolVersion) {
    this.protocolVersion = protocolVersion;
  }

  @Nullable
  @Override
  public String getNetworkProtocolVersion(
      ClientRequest request, @Nullable WebClientResponse response) {
    ClientResponse clientResponse = response == null ? null : response.getResponse();
    return clientResponse == null ? null : protocolVersion.get(clientResponse);
  }

  @Nullable
  @Override
  public String getUrlTemplate(ClientRequest request) {
    // Populated by Spring's string-template URI overloads since 5.0.5.
    Object template =
        request
            .attributes()
            .get("org.springframework.web.reactive.function.client.WebClient.uriTemplate");
    if (!(template instanceof String)) {
      return null;
    }
    return WebClientUriTemplateParser.extractPathTemplate((String) template);
  }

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
    ClientResponse clientResponse = response.getResponse();
    return clientResponse == null ? null : StatusCodes.get(clientResponse);
  }

  @Override
  public List<String> getHttpResponseHeader(
      ClientRequest request, WebClientResponse response, String name) {
    ClientResponse clientResponse = response.getResponse();
    return clientResponse == null ? emptyList() : clientResponse.headers().header(name);
  }

  @Override
  public Collection<String> getHttpResponseHeaderNames(
      ClientRequest request, WebClientResponse response) {
    ClientResponse clientResponse = response.getResponse();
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
    if (response != null && error == null) {
      String errorType = response.getErrorType();
      if (errorType != null) {
        return errorType;
      }
    }
    return HttpErrorType.forClient(this, request, response, error);
  }
}
