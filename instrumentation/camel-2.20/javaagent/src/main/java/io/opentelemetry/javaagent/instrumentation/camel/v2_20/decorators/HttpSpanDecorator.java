/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

// Includes work from:
/*
 * Apache Camel Opentracing Component
 *
 * Licensed to the Apache Software Foundation (ASF) under one or more contributor license
 * agreements. See the NOTICE file distributed with this work for additional information regarding
 * copyright ownership. The ASF licenses this file to You under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance with the License. You may obtain a
 * copy of the License at
 *
 * <p>http://www.apache.org/licenses/LICENSE-2.0
 *
 * <p>Unless required by applicable law or agreed to in writing, software distributed under the
 * License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either
 * express or implied. See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20.decorators;

import static io.opentelemetry.instrumentation.api.internal.HttpConstants._OTHER;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD_ORIGINAL;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;

import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerRoute;
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerRouteSource;
import io.opentelemetry.instrumentation.api.semconv.url.internal.UrlSanitizer;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.instrumentation.camel.v2_20.CamelDirection;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Set;
import javax.annotation.Nullable;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.support.RestConsumerContextPathMatcher;

public class HttpSpanDecorator extends BaseSpanDecorator {

  private static final String POST_METHOD = "POST";
  private static final String GET_METHOD = "GET";
  private static final Set<String> knownMethods =
      AgentCommonConfig.get().getKnownHttpRequestMethods();
  private static final Set<String> sensitiveQueryParameters =
      AgentCommonConfig.get().getSensitiveQueryParameters();

  protected String getProtocol() {
    return "http";
  }

  protected static String getHttpMethod(Exchange exchange, Endpoint endpoint) {
    // 1. Use method provided in header.
    Object method = exchange.getIn().getHeader(Exchange.HTTP_METHOD);
    if (method instanceof String) {
      return (String) method;
    }

    // 2. GET if query string is provided in header.
    if (exchange.getIn().getHeader(Exchange.HTTP_QUERY) != null) {
      return GET_METHOD;
    }

    // 3. GET if endpoint is configured with a query string.
    if (endpoint.getEndpointUri().indexOf('?') != -1) {
      return GET_METHOD;
    }

    // 4. POST if there is data to send (body is not null).
    if (exchange.getIn().getBody() != null) {
      return POST_METHOD;
    }

    // 5. GET otherwise.
    return GET_METHOD;
  }

  @Override
  public String getOperationName(
      Exchange exchange, Endpoint endpoint, CamelDirection camelDirection) {
    // Based on HTTP component documentation:
    String spanName = getHttpMethod(exchange, endpoint);
    if (camelDirection == CamelDirection.INBOUND) {
      String route = getRoute(exchange, endpoint);
      if (route != null && !route.isEmpty()) {
        return spanName + " " + route;
      }
    }
    return spanName;
  }

  @Override
  public void pre(
      AttributesBuilder attributes,
      Exchange exchange,
      Endpoint endpoint,
      CamelDirection camelDirection) {
    super.pre(attributes, exchange, endpoint, camelDirection);

    attributes.put(
        URL_FULL,
        UrlSanitizer.sanitizeUrl(getHttpUrl(exchange, endpoint), sensitiveQueryParameters));

    String method = getHttpMethod(exchange, endpoint);
    if (_OTHER.equals(method) || knownMethods.contains(method)) {
      attributes.put(HTTP_REQUEST_METHOD, method);
    } else {
      attributes.put(HTTP_REQUEST_METHOD, _OTHER);
      attributes.put(HTTP_REQUEST_METHOD_ORIGINAL, method);
    }
  }

  @Nullable
  protected String getRoute(Exchange exchange, Endpoint endpoint) {
    String requestUrl = getRequestUrl(exchange);
    if (requestUrl == null) {
      return null;
    }
    try {
      URI endpointUri = new URI(endpoint.getEndpointUri());
      String endpointScheme = endpointUri.getScheme();
      if (endpointUri.isOpaque()) {
        // Some components wrap the HTTP URI, e.g. jetty:http://host/path.
        endpointUri = new URI(endpointUri.getRawSchemeSpecificPart());
      } else if ("restlet".equals(endpointScheme)) {
        String wrappedUri = endpointUri.getRawSchemeSpecificPart();
        if (wrappedUri.startsWith("//http://") || wrappedUri.startsWith("//https://")) {
          endpointUri = new URI(wrappedUri.substring(2));
        }
      }
      String endpointPath = endpointUri.getRawPath();
      if (endpointPath == null || endpointPath.isEmpty()) {
        return null;
      }
      String requestPath = new URI(requestUrl).getRawPath();
      // Only use the configured path for an exact match. A prefix match may leave a dynamic suffix.
      boolean exactMatch =
          "jetty".equals(endpointScheme)
              ? RestConsumerContextPathMatcher.matchPath(requestPath, endpointPath, false)
              : endpointPath.equals(requestPath);
      return exactMatch ? endpointPath : null;
    } catch (URISyntaxException ignored) {
      return null;
    }
  }

  @Override
  public void updateServerSpanName(
      Context context,
      Exchange camelExchange,
      Endpoint camelEndpoint,
      CamelDirection camelDirection) {
    if (camelDirection != CamelDirection.INBOUND) {
      return;
    }
    HttpServerRoute.update(
        context,
        HttpServerRouteSource.CONTROLLER,
        (c, exchange, endpoint) -> getRoute(exchange, endpoint),
        camelExchange,
        camelEndpoint);
  }

  @Nullable
  protected String getHttpUrl(Exchange exchange, Endpoint endpoint) {
    String requestUrl = getRequestUrl(exchange);
    if (requestUrl != null) {
      return requestUrl;
    }
    String endpointUri = endpoint.getEndpointUri();
    int index = endpointUri.lastIndexOf(getProtocol() + ":");
    return index == -1 ? null : endpointUri.substring(index);
  }

  @Nullable
  private static String getRequestUrl(Exchange exchange) {
    Object url = exchange.getIn().getHeader(Exchange.HTTP_URL);
    if (url instanceof String) {
      return (String) url;
    }
    Object uri = exchange.getIn().getHeader(Exchange.HTTP_URI);
    return uri instanceof String ? (String) uri : null;
  }

  @Override
  public void post(
      AttributesBuilder attributes,
      Exchange exchange,
      Endpoint endpoint,
      CamelDirection camelDirection) {
    Integer responseCode = getHttpResponseStatusCode(exchange, camelDirection);
    if (responseCode != null) {
      attributes.put(HTTP_RESPONSE_STATUS_CODE, responseCode);
    }
  }

  @Nullable
  public static Integer getHttpResponseStatusCode(
      Exchange exchange, CamelDirection camelDirection) {
    Message response;
    if (exchange.hasOut()) {
      response = exchange.getOut();
    } else if (camelDirection == CamelDirection.INBOUND) {
      // HTTP consumers such as Undertow use the input message when there is no output.
      response = exchange.getIn();
    } else {
      return null;
    }
    Object responseCode = response.getHeader(Exchange.HTTP_RESPONSE_CODE);
    return responseCode instanceof Integer ? (Integer) responseCode : null;
  }
}
