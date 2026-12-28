/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20.decorators;

import io.opentelemetry.javaagent.tooling.muzzle.NoMuzzle;
import java.net.URI;
import java.net.URISyntaxException;
import javax.annotation.Nullable;
import javax.servlet.http.HttpServletRequest;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.support.RestConsumerContextPathMatcher;

final class ServletSpanDecorator extends HttpSpanDecorator {

  @Override
  @Nullable
  protected String getRoute(Exchange exchange, Endpoint endpoint) {
    Object request = exchange.getIn().getHeader(Exchange.HTTP_SERVLET_REQUEST);
    if (request == null || !ServletApi.isRequest(request)) {
      return null;
    }
    try {
      URI endpointUri = new URI(endpoint.getEndpointUri());
      String endpointPath = endpointUri.getPath();
      if (endpointPath == null || endpointPath.isEmpty()) {
        return null;
      }
      return getMountedRoute(request, endpointPath, endpointUri.getRawPath());
    } catch (URISyntaxException ignored) {
      return null;
    }
  }

  // Only the servlet decorator calls this; Camel can run without the Servlet API.
  @NoMuzzle
  @Nullable
  private static String getMountedRoute(
      Object request, String endpointPath, String rawEndpointPath) {
    HttpServletRequest servletRequest = (HttpServletRequest) request;
    if (!RestConsumerContextPathMatcher.matchPath(
        servletRequest.getPathInfo(), endpointPath, false)) {
      return null;
    }
    return servletRequest.getContextPath() + servletRequest.getServletPath() + rawEndpointPath;
  }

  private static final class ServletApi {
    @Nullable private static final Class<?> REQUEST_TYPE = loadRequestType();

    static boolean isRequest(Object request) {
      return REQUEST_TYPE != null && REQUEST_TYPE.isInstance(request);
    }

    @Nullable
    private static Class<?> loadRequestType() {
      try {
        return Class.forName(
            "javax.servlet.http.HttpServletRequest", false, ServletApi.class.getClassLoader());
      } catch (ClassNotFoundException ignored) {
        return null;
      }
    }
  }
}
