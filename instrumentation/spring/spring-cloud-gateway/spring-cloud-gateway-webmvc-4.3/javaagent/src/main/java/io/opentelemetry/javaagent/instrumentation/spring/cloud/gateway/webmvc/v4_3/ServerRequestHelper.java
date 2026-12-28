/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.cloud.gateway.webmvc.v4_3;

import static io.opentelemetry.javaagent.instrumentation.spring.cloud.gateway.common.GatewayRouteHelper.ROUTE_ID_ATTRIBUTE;
import static io.opentelemetry.javaagent.instrumentation.spring.cloud.gateway.common.GatewayRouteHelper.ROUTE_URI_ATTRIBUTE;
import static java.util.logging.Level.FINE;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.LocalRootSpan;
import io.opentelemetry.javaagent.instrumentation.spring.cloud.gateway.common.GatewayRouteHelper;
import java.lang.reflect.Field;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import org.springframework.cloud.gateway.server.mvc.common.MvcUtils;
import org.springframework.cloud.gateway.server.mvc.handler.GatewayDelegatingRouterFunction;
import org.springframework.web.servlet.function.ServerRequest;

/**
 * Helper class for extracting Spring Cloud Gateway Server WebMVC route information from
 * ServerRequest and adding it to spans.
 */
public class ServerRequestHelper {
  private static final Logger logger = Logger.getLogger(ServerRequestHelper.class.getName());

  @Nullable private static final Field routeIdField;

  static {
    Field field = null;
    try {
      field = GatewayDelegatingRouterFunction.class.getDeclaredField("routeId");
      field.setAccessible(true);
    } catch (Exception ignored) {
      // Ignored
    }

    routeIdField = field;
  }

  public static void extractAttributes(
      Object gatewayRouterFunction, ServerRequest request, Context context) {
    if (routeIdField == null || !GatewayRouteHelper.shouldCaptureExperimentalSpanAttributes()) {
      return;
    }

    Span serverSpan = LocalRootSpan.fromContextOrNull(context);
    if (serverSpan == null) {
      return;
    }

    String routeId = null;
    try {
      routeId = (String) routeIdField.get(gatewayRouterFunction);
    } catch (Exception e) {
      logger.log(FINE, "Failed to read Spring Cloud Gateway route ID", e);
    }

    String convergedRouteId = GatewayRouteHelper.convergeRouteId(routeId);
    serverSpan.setAttribute(ROUTE_ID_ATTRIBUTE, convergedRouteId);

    request
        .attribute(MvcUtils.GATEWAY_REQUEST_URL_ATTR)
        .ifPresent(uri -> serverSpan.setAttribute(ROUTE_URI_ATTRIBUTE, uri.toString()));
  }

  private ServerRequestHelper() {}
}
