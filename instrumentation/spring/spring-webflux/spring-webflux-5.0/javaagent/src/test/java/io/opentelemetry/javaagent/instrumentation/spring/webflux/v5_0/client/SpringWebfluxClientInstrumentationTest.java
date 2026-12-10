/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.webflux.v5_0.client;

import static io.opentelemetry.api.trace.SpanKind.CLIENT;
import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;
import static java.util.Collections.emptyMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.instrumentation.spring.webflux.client.AbstractSpringWebfluxClientInstrumentationTest;
import io.opentelemetry.instrumentation.test.utils.PortUtils;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

class SpringWebfluxClientInstrumentationTest
    extends AbstractSpringWebfluxClientInstrumentationTest {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpClientInstrumentationExtension.forAgent();

  @Override
  protected boolean supportsUriTemplates() {
    return testLatestDeps();
  }

  @Override
  protected boolean includesBasePathInUriTemplate() {
    return testLatestDeps();
  }

  @Override
  protected WebClient.Builder instrument(WebClient.Builder builder) {
    return builder;
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    super.configure(optionsBuilder);

    optionsBuilder.setHttpAttributes(uri -> {
      Set<AttributeKey<?>> attributes =
          new HashSet<>(HttpClientTestOptions.DEFAULT_HTTP_ATTRIBUTES);
      if (uri.getPort() == PortUtils.UNUSABLE_PORT || uri.getHost().equals("192.0.2.1")) {
        attributes.remove(NETWORK_PROTOCOL_VERSION);
      }
      return attributes;
    });

    // Disable remote connection tests on Windows due to reactor-netty creating extra spans
    if (OS.WINDOWS.isCurrentOs()) {
      optionsBuilder.setTestRemoteConnection(false);
    }
  }

  @Test
  void shouldAddProtocolVersionToDurationMetric() {
    URI uri = resolveAddress("/success");
    int responseCode = sendRequest(buildRequest("GET", uri, emptyMap()), "GET", uri, emptyMap());

    assertThat(responseCode).isEqualTo(200);

    testing.waitAndAssertMetrics(
        "io.opentelemetry.spring-webflux-5.0",
        metric ->
            metric
                .hasName("http.client.request.duration")
                .hasHistogramPointsSatisfying(point ->
                    point.hasAttributesSatisfyingExactly(
                        equalTo(HTTP_REQUEST_METHOD, "GET"),
                        equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
                        equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                        equalTo(SERVER_ADDRESS, uri.getHost()),
                        equalTo(SERVER_PORT, uri.getPort()))));
  }

  @Test
  void shouldReportEmptyExchange() {
    String url = "http://localhost:8080/empty";
    WebClient client = WebClient.builder().exchangeFunction(request -> Mono.empty()).build();

    assertThat(
            catchThrowable(() -> client.get().uri(url).retrieve().bodyToMono(String.class).block()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("The underlying HTTP client completed without emitting a response.");

    testing.waitAndAssertTraces(trace -> {
      assertThat(trace.getSpan(0).getInstrumentationScopeInfo().getName())
          .isEqualTo("io.opentelemetry.spring-webflux-5.0");
      trace.hasSpansSatisfyingExactly(span ->
          span.hasName("GET")
              .hasKind(CLIENT)
              .hasNoParent()
              .hasStatus(StatusData.error())
              .hasException(null)
              .hasAttributesSatisfyingExactly(
                  equalTo(HTTP_REQUEST_METHOD, "GET"),
                  equalTo(URL_FULL, url),
                  equalTo(SERVER_ADDRESS, "localhost"),
                  equalTo(SERVER_PORT, 8080),
                  equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()),
                  equalTo(ERROR_TYPE, "no_response")));
    });
    testing.waitAndAssertMetrics(
        "io.opentelemetry.spring-webflux-5.0",
        metric ->
            metric
                .hasName("http.client.request.duration")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasAttributesSatisfyingExactly(
                            equalTo(HTTP_REQUEST_METHOD, "GET"),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, 8080),
                            equalTo(ERROR_TYPE, "no_response"))));
    assertThat(testing.logRecords()).isEmpty();
  }

  @Test
  void shouldReportCancellation() {
    String url = "http://localhost:8080/empty";
    WebClient client = WebClient.builder().exchangeFunction(request -> Mono.never()).build();

    client.get().uri(url).retrieve().bodyToMono(String.class).subscribe().dispose();

    testing.waitAndAssertTraces(trace -> {
      assertThat(trace.getSpan(0).getInstrumentationScopeInfo().getName())
          .isEqualTo("io.opentelemetry.spring-webflux-5.0");
      trace.hasSpansSatisfyingExactly(span ->
          span.hasName("GET")
              .hasKind(CLIENT)
              .hasNoParent()
              .hasStatus(StatusData.unset())
              .hasException(null)
              .hasAttributesSatisfyingExactly(
                  equalTo(HTTP_REQUEST_METHOD, "GET"),
                  equalTo(URL_FULL, url),
                  equalTo(SERVER_ADDRESS, "localhost"),
                  equalTo(SERVER_PORT, 8080),
                  equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()),
                  equalTo(ERROR_TYPE, "cancelled")));
    });
    testing.waitAndAssertMetrics(
        "io.opentelemetry.spring-webflux-5.0",
        metric ->
            metric
                .hasName("http.client.request.duration")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasAttributesSatisfyingExactly(
                            equalTo(HTTP_REQUEST_METHOD, "GET"),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, 8080),
                            equalTo(ERROR_TYPE, "cancelled"))));
    assertThat(testing.logRecords()).isEmpty();
  }
}
