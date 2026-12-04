/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webmvc.v6_0;

import static io.opentelemetry.instrumentation.api.semconv.http.HttpServerRouteSource.CONTROLLER;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;
import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerRoute;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

class WebMvcRouteInterceptorTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void unrelatedHandlerDoesNotUseFunctionalRequestAttribute(boolean preflight) throws Exception {
    MockHttpServletRequest request = request(preflight);

    assertRoute(request, null);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void originalFunctionalHandlerOnlyIdentifiesPreflight(boolean preflight) throws Exception {
    MockHttpServletRequest request = request(preflight);
    HandlerFunction<ServerResponse> handler = serverRequest -> ServerResponse.ok().build();
    request.setAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, handler);

    assertRoute(request, preflight ? "/app/items/{id}" : null);
  }

  @ParameterizedTest
  @EnumSource(value = DispatcherType.class, names = "REQUEST", mode = EnumSource.Mode.EXCLUDE)
  void ignoresOtherDispatches(DispatcherType dispatcherType) throws Exception {
    MockHttpServletRequest request = request(true);
    request.setDispatcherType(dispatcherType);
    HandlerFunction<ServerResponse> handler = serverRequest -> ServerResponse.ok().build();
    request.setAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, handler);

    assertRoute(request, null);
  }

  @Test
  void filterRecoversFunctionalPreflightWithoutInterceptor() throws Exception {
    MockHttpServletRequest request = request(true);

    assertRoute(request, "/app/items/{id}", false, true);
  }

  @Test
  void filterIgnoresForwardedFunctionalMatchFromWrappedRequest() throws Exception {
    MockHttpServletRequest request = request(true);
    WebMvcTelemetryProducingFilter filter =
        (WebMvcTelemetryProducingFilter)
            SpringWebMvcTelemetry.create(testing.getOpenTelemetry()).createServletFilter();

    filter.doFilterInternal(
        request,
        new MockHttpServletResponse(),
        (req, resp) -> {
          HttpServletRequest forwardedRequest =
              new HttpServletRequestWrapper((HttpServletRequest) req) {
                @Override
                public DispatcherType getDispatcherType() {
                  return DispatcherType.FORWARD;
                }
              };
          forwardedRequest.setAttribute(
              HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/items/{id}");
          forwardedRequest.setAttribute(
              HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE,
              (HandlerFunction<ServerResponse>) serverRequest -> ServerResponse.ok().build());
          forwardedRequest.setAttribute(
              RouterFunctions.REQUEST_ATTRIBUTE,
              ServerRequest.create(forwardedRequest, emptyList()));
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("OPTIONS")
                .hasKind(SpanKind.SERVER)
                .hasAttributesSatisfying(
                    attributes -> assertThat(attributes.get(HTTP_ROUTE)).isNull())));
  }

  @Test
  void filterIgnoresRemovedIncludePattern() throws Exception {
    MockHttpServletRequest request = request(true);
    WebMvcTelemetryProducingFilter filter =
        (WebMvcTelemetryProducingFilter)
            SpringWebMvcTelemetry.create(testing.getOpenTelemetry()).createServletFilter();

    filter.doFilterInternal(
        request,
        new MockHttpServletResponse(),
        (req, resp) -> {
          req.setAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, new Object());
          req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/included/{id}");
          req.removeAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE);
          req.removeAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
          req.setAttribute(
              HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE,
              (HandlerFunction<ServerResponse>) serverRequest -> ServerResponse.ok().build());
          req.setAttribute(
              RouterFunctions.REQUEST_ATTRIBUTE,
              ServerRequest.create((HttpServletRequest) req, emptyList()));
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("OPTIONS")
                .hasKind(SpanKind.SERVER)
                .hasAttributesSatisfying(
                    attributes -> assertThat(attributes.get(HTTP_ROUTE)).isNull())));
  }

  @Test
  void filterRetainsFunctionalMatchAfterAttributeRemoval() throws Exception {
    MockHttpServletRequest request = request(true);
    WebMvcTelemetryProducingFilter filter =
        (WebMvcTelemetryProducingFilter)
            SpringWebMvcTelemetry.create(testing.getOpenTelemetry()).createServletFilter();

    filter.doFilterInternal(
        request,
        new MockHttpServletResponse(),
        (req, resp) -> {
          req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/items/{id}");
          req.setAttribute(
              HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE,
              (HandlerFunction<ServerResponse>) serverRequest -> ServerResponse.ok().build());
          req.setAttribute(
              RouterFunctions.REQUEST_ATTRIBUTE,
              ServerRequest.create((HttpServletRequest) req, emptyList()));
          HttpServletRequest includedRequest =
              new HttpServletRequestWrapper((HttpServletRequest) req) {
                @Override
                public DispatcherType getDispatcherType() {
                  return DispatcherType.INCLUDE;
                }
              };
          includedRequest.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/included");
          includedRequest.setAttribute(
              HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, new Object());
          includedRequest.setAttribute(
              RouterFunctions.REQUEST_ATTRIBUTE,
              ServerRequest.create(includedRequest, emptyList()));
          req.removeAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE);
          req.removeAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("OPTIONS /app/items/{id}")
                .hasKind(SpanKind.SERVER)
                .hasAttribute(equalTo(HTTP_ROUTE, "/app/items/{id}"))));
  }

  @Test
  void filterPreservesPreviouslyRecordedRoute() throws Exception {
    MockHttpServletRequest request = request(true);
    HandlerFunction<ServerResponse> handler = serverRequest -> ServerResponse.ok().build();
    request.setAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, handler);
    WebMvcTelemetryProducingFilter filter =
        (WebMvcTelemetryProducingFilter)
            SpringWebMvcTelemetry.create(testing.getOpenTelemetry()).createServletFilter();

    filter.doFilterInternal(
        request,
        new MockHttpServletResponse(),
        (req, resp) -> HttpServerRoute.update(Context.current(), CONTROLLER, "/original/{id}"));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("OPTIONS /original/{id}")
                .hasKind(SpanKind.SERVER)
                .hasAttribute(equalTo(HTTP_ROUTE, "/original/{id}"))));
  }

  private static MockHttpServletRequest request(boolean preflight) {
    MockHttpServletRequest request =
        new MockHttpServletRequest(preflight ? "OPTIONS" : "GET", "/app/items/42");
    request.setContextPath("/app");
    request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/items/{id}");
    request.setAttribute(
        RouterFunctions.REQUEST_ATTRIBUTE, ServerRequest.create(request, emptyList()));
    if (preflight) {
      request.addHeader("Origin", "https://example.com");
      request.addHeader("Access-Control-Request-Method", "GET");
    }
    return request;
  }

  private static void assertRoute(MockHttpServletRequest request, String route) throws Exception {
    assertRoute(request, route, true);
  }

  private static void assertRoute(
      MockHttpServletRequest request, String route, boolean invokeInterceptor) throws Exception {
    assertRoute(request, route, invokeInterceptor, false);
  }

  private static void assertRoute(
      MockHttpServletRequest request,
      String route,
      boolean invokeInterceptor,
      boolean publishFunctionalMatch)
      throws Exception {
    WebMvcTelemetryProducingFilter filter =
        (WebMvcTelemetryProducingFilter)
            SpringWebMvcTelemetry.create(testing.getOpenTelemetry()).createServletFilter();
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilterInternal(
        request,
        response,
        (req, resp) -> {
          if (publishFunctionalMatch) {
            req.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/items/{id}");
            req.setAttribute(
                HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE,
                (HandlerFunction<ServerResponse>) serverRequest -> ServerResponse.ok().build());
            req.setAttribute(
                RouterFunctions.REQUEST_ATTRIBUTE,
                ServerRequest.create((HttpServletRequest) req, emptyList()));
          }
          if (invokeInterceptor) {
            assertThat(new WebMvcRouteInterceptor().preHandle(request, response, new Object()))
                .isTrue();
          }
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> {
          span.hasName(request.getMethod() + (route == null ? "" : " " + route))
              .hasKind(SpanKind.SERVER);
          if (route == null) {
            span.hasAttributesSatisfying(
                attributes -> assertThat(attributes.get(HTTP_ROUTE)).isNull());
          } else {
            span.hasAttribute(equalTo(HTTP_ROUTE, route));
          }
        }));
  }
}
