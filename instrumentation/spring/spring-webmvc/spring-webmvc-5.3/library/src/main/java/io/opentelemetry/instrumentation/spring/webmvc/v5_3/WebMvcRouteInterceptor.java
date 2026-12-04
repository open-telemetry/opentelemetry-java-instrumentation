/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webmvc.v5_3;

import static io.opentelemetry.instrumentation.api.semconv.http.HttpServerRouteSource.CONTROLLER;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerRoute;
import javax.servlet.DispatcherType;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;

final class WebMvcRouteInterceptor implements HandlerInterceptor {
  static final ContextKey<Context> SERVER_CONTEXT = ContextKey.named("otel-spring-webmvc-server");

  @Override
  public boolean preHandle(
      HttpServletRequest request, HttpServletResponse response, Object handler) {
    if (request.getDispatcherType() != DispatcherType.REQUEST) {
      return true;
    }

    // Spring replaces the matched handler when processing a CORS preflight request.
    Object matchedHandler = request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE);
    boolean functionalRoute =
        handler instanceof HandlerFunction<?>
            || (CorsUtils.isPreFlightRequest(request)
                && (matchedHandler instanceof HandlerFunction<?>
                    || (matchedHandler == null
                        && request.getAttribute(RouterFunctions.REQUEST_ATTRIBUTE)
                            instanceof ServerRequest
                        && request.getAttribute(RouterFunctions.MATCHING_PATTERN_ATTRIBUTE)
                            != null)));
    if (!(handler instanceof HandlerMethod || functionalRoute)) {
      return true;
    }

    Context context = Context.current().get(SERVER_CONTEXT);
    if (context == null) {
      return true;
    }

    Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    if (pattern == null && functionalRoute) {
      // Early Spring 5.3 versions publish only the functional router's PathPattern.
      pattern = request.getAttribute(RouterFunctions.MATCHING_PATTERN_ATTRIBUTE);
    }
    if (pattern != null) {
      HttpServerRoute.update(
          context, CONTROLLER, HttpRouteSupport.prependContextPath(request, pattern.toString()));
    }
    return true;
  }
}
