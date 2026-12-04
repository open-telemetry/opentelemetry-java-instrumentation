/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webmvc.v5_3;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;
import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import javax.servlet.DispatcherType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;
import org.springframework.web.util.pattern.PathPatternParser;

class WebMvcRouteInterceptorTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void earlySpring53UsesFunctionalPattern(boolean preflight) throws Exception {
    MockHttpServletRequest request = request(preflight);
    request.setAttribute(
        RouterFunctions.MATCHING_PATTERN_ATTRIBUTE, new PathPatternParser().parse("/items/{id}"));
    HandlerFunction<ServerResponse> handler = serverRequest -> ServerResponse.ok().build();

    assertRoute(request, handler, "/app/items/{id}");
  }

  @Test
  void prefersBestMatchingPattern() throws Exception {
    MockHttpServletRequest request = request(true);
    request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/items/{id}");
    request.setAttribute(
        RouterFunctions.MATCHING_PATTERN_ATTRIBUTE, new PathPatternParser().parse("/other/{id}"));
    HandlerFunction<ServerResponse> handler = serverRequest -> ServerResponse.ok().build();

    assertRoute(request, handler, "/app/items/{id}");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void unmatchedFunctionalRequestDoesNotIdentifyUnrelatedHandler(boolean preflight)
      throws Exception {
    MockHttpServletRequest request = request(preflight);
    request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/unrelated/**");

    assertRoute(request, new Object(), null);
  }

  @Test
  void functionalPatternDoesNotIdentifyUnrelatedNonPreflightHandler() throws Exception {
    MockHttpServletRequest request = request(false);
    request.setAttribute(
        RouterFunctions.MATCHING_PATTERN_ATTRIBUTE, new PathPatternParser().parse("/items/{id}"));

    assertRoute(request, new Object(), null);
  }

  @Test
  void functionalPatternWithoutServerRequestDoesNotIdentifyUnrelatedHandler() throws Exception {
    MockHttpServletRequest request = request(true);
    request.removeAttribute(RouterFunctions.REQUEST_ATTRIBUTE);
    request.setAttribute(
        RouterFunctions.MATCHING_PATTERN_ATTRIBUTE, new PathPatternParser().parse("/items/{id}"));

    assertRoute(request, new Object(), null);
  }

  @Test
  void legacyMarkersDoNotOverrideNonFunctionalMatchedHandler() throws Exception {
    MockHttpServletRequest request = request(true);
    request.setAttribute(
        RouterFunctions.MATCHING_PATTERN_ATTRIBUTE, new PathPatternParser().parse("/items/{id}"));
    request.setAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, new Object());
    request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/unrelated/**");

    assertRoute(request, new Object(), null);
  }

  @Test
  void legacyMarkersDoNotIdentifyPreflightWithoutMatchedHandler() throws Exception {
    MockHttpServletRequest request = request(true);
    request.setAttribute(
        RouterFunctions.MATCHING_PATTERN_ATTRIBUTE, new PathPatternParser().parse("/items/{id}"));

    assertRoute(request, new Object(), null);
  }

  @Test
  void publishedFunctionalHandlerIdentifiesPreflight() throws Exception {
    MockHttpServletRequest request = request(true);
    HandlerFunction<ServerResponse> handler = serverRequest -> ServerResponse.ok().build();
    request.setAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE, handler);
    request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/items/{id}");

    assertRoute(request, new Object(), "/app/items/{id}");
  }

  @Test
  void annotatedHandlerDoesNotUseFunctionalFallback() throws Exception {
    MockHttpServletRequest request = request(false);
    request.setAttribute(
        RouterFunctions.MATCHING_PATTERN_ATTRIBUTE, new PathPatternParser().parse("/items/{id}"));
    HandlerMethod handler =
        new HandlerMethod(new Controller(), Controller.class.getMethod("handle"));

    assertRoute(request, handler, null);
  }

  @ParameterizedTest
  @EnumSource(value = DispatcherType.class, names = "REQUEST", mode = EnumSource.Mode.EXCLUDE)
  void ignoresOtherDispatches(DispatcherType dispatcherType) throws Exception {
    MockHttpServletRequest request = request(true);
    request.setDispatcherType(dispatcherType);
    request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/items/{id}");
    request.setAttribute(
        RouterFunctions.MATCHING_PATTERN_ATTRIBUTE, new PathPatternParser().parse("/items/{id}"));

    assertRoute(request, new Object(), null);
  }

  private static MockHttpServletRequest request(boolean preflight) {
    MockHttpServletRequest request =
        new MockHttpServletRequest(preflight ? "OPTIONS" : "GET", "/app/items/42");
    request.setContextPath("/app");
    if (preflight) {
      request.addHeader("Origin", "https://example.com");
      request.addHeader("Access-Control-Request-Method", "GET");
    }
    request.setAttribute(
        RouterFunctions.REQUEST_ATTRIBUTE, ServerRequest.create(request, emptyList()));
    return request;
  }

  private static void assertRoute(MockHttpServletRequest request, Object handler, String route)
      throws Exception {
    WebMvcTelemetryProducingFilter filter =
        (WebMvcTelemetryProducingFilter)
            SpringWebMvcTelemetry.create(testing.getOpenTelemetry()).createServletFilter();
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilterInternal(
        request,
        response,
        (req, resp) ->
            assertThat(new WebMvcRouteInterceptor().preHandle(request, response, handler))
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

  static class Controller {
    public void handle() {}
  }
}
