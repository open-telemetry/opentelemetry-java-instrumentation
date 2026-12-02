/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3;

import static io.opentelemetry.api.trace.SpanKind.CLIENT;
import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsSpanEvents;
import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.opentelemetry.instrumentation.spring.webflux.client.AbstractSpringWebfluxClientInstrumentationTest;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

class SpringWebfluxClientInstrumentationTest
    extends AbstractSpringWebfluxClientInstrumentationTest {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpClientInstrumentationExtension.forLibrary();

  private static final String EMPTY_EXCHANGE_URL = "http://localhost:8080/empty";

  @Test
  void shouldEndInstrumentationOnEmptyExchange() {
    WebClient client =
        instrument(WebClient.builder().exchangeFunction(request -> Mono.empty())).build();

    Throwable thrown =
        catchThrowable(
            () -> client.get().uri(EMPTY_EXCHANGE_URL).retrieve().toBodilessEntity().block());

    assertThat(thrown)
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("The underlying HTTP client completed without emitting a response.");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET")
                .hasKind(CLIENT)
                .hasNoParent()
                .hasStatus(StatusData.error())
                .hasException(emitExceptionAsSpanEvents() ? thrown : null)
                .hasAttributesSatisfyingExactly(
                    equalTo(HTTP_REQUEST_METHOD, "GET"),
                    equalTo(URL_FULL, EMPTY_EXCHANGE_URL),
                    equalTo(SERVER_ADDRESS, "localhost"),
                    equalTo(SERVER_PORT, 8080),
                    equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()),
                    equalTo(ERROR_TYPE, IllegalStateException.class.getName()))));

    testing.waitAndAssertMetrics(
        "io.opentelemetry.spring-webflux-5.3",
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
                            equalTo(ERROR_TYPE, IllegalStateException.class.getName()))));
  }

  @Test
  void shouldAllowOuterFilterToRecoverEmptyExchange() {
    WebClient.Builder builder =
        WebClient.builder()
            .exchangeFunction(request -> Mono.empty())
            .filter((request, next) ->
                next.exchange(request)
                    .switchIfEmpty(
                        Mono.fromSupplier(
                            () -> ClientResponse.create(HttpStatus.OK).body("fallback").build())));
    WebClient client = instrument(builder).build();

    assertThat(client.get().uri(EMPTY_EXCHANGE_URL).retrieve().bodyToMono(String.class).block())
        .isEqualTo("fallback");
  }

  @Override
  protected WebClient.Builder instrument(WebClient.Builder builder) {
    SpringWebfluxClientTelemetry instrumentation =
        SpringWebfluxClientTelemetry.builder(testing.getOpenTelemetry())
            .setRequestHeaders(AbstractHttpClientTest.TEST_HEADERS)
            .setResponseHeaders(AbstractHttpClientTest.TEST_HEADERS)
            .build();
    return builder.filter(instrumentation.createFilterAndRegisterReactorHook());
  }
}
