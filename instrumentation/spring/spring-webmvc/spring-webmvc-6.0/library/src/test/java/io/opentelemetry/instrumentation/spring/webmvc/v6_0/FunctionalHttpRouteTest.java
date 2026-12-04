/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webmvc.v6_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.web.servlet.function.RequestPredicates.GET;
import static org.springframework.web.servlet.function.RouterFunctions.route;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.testing.internal.armeria.client.WebClient;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.ServerResponse;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    classes = FunctionalHttpRouteTest.TestApplication.class,
    properties = {"server.servlet.context-path=/app", "spring.mvc.servlet.load-on-startup=1"})
class FunctionalHttpRouteTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Value("${local.server.port}")
  private int port;

  @Autowired private AtomicInteger matches;
  @Autowired private AtomicInteger forwards;
  @Autowired private LongAdder interceptorCalls;
  @Autowired private AtomicReference<RouteAttributes> forwardedRouteAttributes;
  @Autowired private AtomicReference<RouteAttributes> observedRouteAttributes;

  @Test
  void functionalEndpointUsesMatchedRoute() {
    int matchesBefore = matches.get();
    AggregatedHttpResponse response =
        WebClient.of("http://localhost:" + port).get("/app/items/42").aggregate().join();
    assertThat(response.status().code()).isEqualTo(200);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET /app/items/{id}")
                .hasKind(SpanKind.SERVER)
                .hasAttribute(equalTo(HTTP_ROUTE, "/app/items/{id}"))));
    assertThat(matches.get()).isEqualTo(matchesBefore + 1);
  }

  @Test
  void functionalCorsPreflightUsesMatchedRoute() {
    int matchesBefore = matches.get();
    AggregatedHttpResponse response =
        WebClient.of("http://localhost:" + port)
            .prepare()
            .options("/app/items/42")
            .header("Origin", "https://example.com")
            .header("Access-Control-Request-Method", "GET")
            .execute()
            .aggregate()
            .join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.headers().get("Access-Control-Allow-Origin"))
        .isEqualTo("https://example.com");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("OPTIONS /app/items/{id}")
                .hasKind(SpanKind.SERVER)
                .hasAttribute(equalTo(HTTP_ROUTE, "/app/items/{id}"))));
    assertThat(matches.get()).isEqualTo(matchesBefore + 1);
  }

  @Test
  void rejectedFunctionalCorsPreflightUsesMatchedRoute() {
    int matchesBefore = matches.get();
    long interceptorCallsBefore = interceptorCalls.sum();
    AggregatedHttpResponse response =
        WebClient.of("http://localhost:" + port)
            .prepare()
            .options("/app/items/42")
            .header("Origin", "https://denied.example.com")
            .header("Access-Control-Request-Method", "GET")
            .execute()
            .aggregate()
            .join();
    assertThat(response.status().code()).isEqualTo(403);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("OPTIONS /app/items/{id}")
                .hasKind(SpanKind.SERVER)
                .hasAttribute(equalTo(HTTP_ROUTE, "/app/items/{id}"))));
    assertThat(matches.get()).isEqualTo(matchesBefore + 1);
    boolean preflightInterceptor =
        ClassUtils.isPresent(
            "org.springframework.web.cors.PreFlightRequestHandler", getClass().getClassLoader());
    assertThat(interceptorCalls.sum())
        .isEqualTo(interceptorCallsBefore + (preflightInterceptor ? 0 : 1));
  }

  @Test
  void forwardedFunctionalCorsPreflightDoesNotUseForwardedRoute() {
    int matchesBefore = matches.get();
    int forwardsBefore = forwards.get();
    AggregatedHttpResponse response =
        WebClient.of("http://localhost:" + port)
            .prepare()
            .options("/app/forward-preflight/42")
            .header("Origin", "https://example.com")
            .header("Access-Control-Request-Method", "GET")
            .execute()
            .aggregate()
            .join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(forwards.get()).isEqualTo(forwardsBefore + 1);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> {
          span.hasName("OPTIONS")
              .hasKind(SpanKind.SERVER)
              .hasAttributesSatisfying(
                  attributes -> assertThat(attributes.get(HTTP_ROUTE)).isNull());
        }));
    assertThat(matches.get()).isEqualTo(matchesBefore + 1);
  }

  @Test
  void forwardedFunctionalCorsPreflightKeepsOriginalAnnotatedRoute() {
    int matchesBefore = matches.get();
    int forwardsBefore = forwards.get();
    forwardedRouteAttributes.set(null);
    observedRouteAttributes.set(null);
    AggregatedHttpResponse response =
        WebClient.of("http://localhost:" + port)
            .prepare()
            .options("/app/entry/42")
            .header("Origin", "https://example.com")
            .header("Access-Control-Request-Method", "GET")
            .execute()
            .aggregate()
            .join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(forwards.get()).isEqualTo(forwardsBefore + 1);

    RouteAttributes forwardedAttributes = forwardedRouteAttributes.get();
    RouteAttributes observedAttributes = observedRouteAttributes.get();
    assertThat(forwardedAttributes).isNotNull();
    assertThat(observedAttributes).isNotNull();
    assertThat(forwardedAttributes.handler).isInstanceOf(HandlerFunction.class);
    assertThat(observedAttributes.handler).isSameAs(forwardedAttributes.handler);
    assertThat(observedAttributes.pattern).isEqualTo(forwardedAttributes.pattern);
    assertThat(observedAttributes.pattern).isEqualTo("/items/{id}");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("OPTIONS /app/entry/{id}")
                .hasKind(SpanKind.SERVER)
                .hasAttribute(equalTo(HTTP_ROUTE, "/app/entry/{id}"))));
    assertThat(matches.get()).isEqualTo(matchesBefore + 1);
  }

  @Test
  void forwardKeepsOriginalRoute() {
    AggregatedHttpResponse response =
        WebClient.of("http://localhost:" + port).get("/app/entry/42").aggregate().join();
    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.contentUtf8()).isEqualTo("42");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET /app/entry/{id}")
                .hasKind(SpanKind.SERVER)
                .hasAttribute(equalTo(HTTP_ROUTE, "/app/entry/{id}"))));
  }

  @Test
  void requestRejectedBeforeMvcUsesFallbackRoute() {
    AggregatedHttpResponse response =
        WebClient.of("http://localhost:" + port).get("/app/blocked/42").aggregate().join();
    assertThat(response.status().code()).isEqualTo(401);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET /app/blocked/{id}")
                .hasKind(SpanKind.SERVER)
                .hasAttribute(equalTo(HTTP_ROUTE, "/app/blocked/{id}"))));
  }

  @EnableAutoConfiguration
  @Import(TestController.class)
  static class TestApplication {

    @Bean
    FilterRegistrationBean<Filter> routeAttributesObserverFilter(
        AtomicReference<RouteAttributes> observedRouteAttributes) {
      FilterRegistrationBean<Filter> registration =
          new FilterRegistrationBean<>((request, response, chain) -> {
            chain.doFilter(request, response);
            observedRouteAttributes.set(new RouteAttributes((HttpServletRequest) request));
          });
      registration.addUrlPatterns("/entry/*");
      registration.setName("routeAttributesObserverFilter");
      registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
      return registration;
    }

    @Bean
    FilterRegistrationBean<Filter> telemetryFilter() {
      FilterRegistrationBean<Filter> registration =
          new FilterRegistrationBean<>(
              SpringWebMvcTelemetry.create(GlobalOpenTelemetry.get()).createServletFilter());
      registration.setName("telemetryFilter");
      registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
      return registration;
    }

    @Bean
    WebMvcConfigurer telemetryRouteConfigurer() {
      return SpringWebMvcTelemetry.createWebMvcConfigurer();
    }

    @Bean
    WebMvcConfigurer corsConfigurer(LongAdder interceptorCalls) {
      return new WebMvcConfigurer() {
        @Override
        public void addCorsMappings(CorsRegistry registry) {
          registry
              .addMapping("/items/**")
              .allowedOrigins("https://example.com")
              .allowedMethods("GET");
        }

        @Override
        public void addInterceptors(InterceptorRegistry registry) {
          registry.addInterceptor(
              new HandlerInterceptor() {
                @Override
                public boolean preHandle(
                    HttpServletRequest request, HttpServletResponse response, Object handler) {
                  interceptorCalls.increment();
                  return true;
                }
              });
        }
      };
    }

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> rejectingFilter() {
      FilterRegistrationBean<OncePerRequestFilter> registration =
          new FilterRegistrationBean<>(
              new OncePerRequestFilter() {
                @Override
                protected void doFilterInternal(
                    HttpServletRequest request, HttpServletResponse response, FilterChain chain) {
                  response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                }
              });
      registration.addUrlPatterns("/blocked/*");
      registration.setName("rejectingFilter");
      registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 2);
      return registration;
    }

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> forwardingPreflightFilter(
        AtomicInteger forwards, AtomicReference<RouteAttributes> forwardedRouteAttributes) {
      FilterRegistrationBean<OncePerRequestFilter> registration =
          new FilterRegistrationBean<>(
              new OncePerRequestFilter() {
                @Override
                protected void doFilterInternal(
                    HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws ServletException, IOException {
                  if (!"OPTIONS".equals(request.getMethod())) {
                    chain.doFilter(request, response);
                    return;
                  }
                  forwards.incrementAndGet();
                  request.getRequestDispatcher("/items/42").forward(request, response);
                  if (request.getRequestURI().endsWith("/entry/42")) {
                    forwardedRouteAttributes.set(new RouteAttributes(request));
                  }
                }
              });
      registration.addUrlPatterns("/forward-preflight/*", "/entry/*");
      registration.setName("forwardingPreflightFilter");
      registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
      return registration;
    }

    @Bean
    AtomicInteger matches() {
      return new AtomicInteger();
    }

    @Bean
    AtomicInteger forwards() {
      return new AtomicInteger();
    }

    @Bean
    AtomicReference<RouteAttributes> forwardedRouteAttributes() {
      return new AtomicReference<>();
    }

    @Bean
    AtomicReference<RouteAttributes> observedRouteAttributes() {
      return new AtomicReference<>();
    }

    @Bean
    LongAdder interceptorCalls() {
      return new LongAdder();
    }

    @Bean
    RouterFunction<ServerResponse> itemsRoute(AtomicInteger matches) {
      return route(
          GET("/items/{id}")
              .and(request -> {
                matches.incrementAndGet();
                return true;
              }),
          request -> ServerResponse.ok().body(request.pathVariable("id")));
    }
  }

  private static final class RouteAttributes {
    final Object handler;
    final Object pattern;

    RouteAttributes(HttpServletRequest request) {
      handler = request.getAttribute(HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE);
      pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    }
  }

  @RestController
  static class TestController {
    @GetMapping("/entry/{id}")
    void forward(
        @PathVariable("id") String id, HttpServletRequest request, HttpServletResponse response)
        throws ServletException, IOException {
      request.getRequestDispatcher("/items/" + id).forward(request, response);
    }

    @GetMapping("/blocked/{id}")
    String blocked(@PathVariable("id") String id) {
      return id;
    }
  }
}
