/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webmvc.v6_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;
import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import jakarta.servlet.DispatcherType;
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
    WebMvcTelemetryProducingFilter filter =
        (WebMvcTelemetryProducingFilter)
            SpringWebMvcTelemetry.create(testing.getOpenTelemetry()).createServletFilter();
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilterInternal(
        request,
        response,
        (req, resp) ->
            assertThat(new WebMvcRouteInterceptor().preHandle(request, response, new Object()))
                .isTrue());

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
