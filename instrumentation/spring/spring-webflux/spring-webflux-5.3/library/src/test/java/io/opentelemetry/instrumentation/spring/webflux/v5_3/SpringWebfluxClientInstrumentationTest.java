/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.spring.webflux.client.AbstractSpringWebfluxClientInstrumentationTest;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.internal.Experimental;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.reactivestreams.Subscription;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;

class SpringWebfluxClientInstrumentationTest
    extends AbstractSpringWebfluxClientInstrumentationTest {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpClientInstrumentationExtension.forLibrary();

  @Test
  void shouldNotRecordCancellationWhenCancelledDuringSuccessfulResponse() {
    AtomicBoolean received = new AtomicBoolean();
    SpringWebfluxClientTelemetry telemetry =
        SpringWebfluxClientTelemetry.builder(testing.getOpenTelemetry()).build();
    ClientRequest request =
        ClientRequest.create(HttpMethod.GET, URI.create("http://localhost:8080/success")).build();
    ClientResponse response = ClientResponse.create(HttpStatus.OK).build();

    telemetry
        .createFilterAndRegisterReactorHook()
        .filter(request, ignored -> Mono.just(response))
        .subscribe(
            new CoreSubscriber<ClientResponse>() {
              private Subscription subscription;

              @Override
              public void onSubscribe(Subscription subscription) {
                this.subscription = subscription;
                subscription.request(1);
              }

              @Override
              public void onNext(ClientResponse actual) {
                assertThat(actual).isSameAs(response);
                subscription.cancel();
                received.set(true);
              }

              @Override
              public void onError(Throwable error) {
                throw new AssertionError(error);
              }

              @Override
              public void onComplete() {}
            });

    assertThat(received).isTrue();
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("GET").hasKind(SpanKind.CLIENT).hasNoParent()));
    testing.waitAndAssertMetrics(
        instrumentationScopeName(),
        metric ->
            metric
                .hasName("http.client.request.duration")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasAttributesSatisfyingExactly(
                            equalTo(HTTP_REQUEST_METHOD, "GET"),
                            equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, 8080))));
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

    assertEmptyExchangeTelemetry();
  }

  @Test
  void shouldEndOnlyOnceWhenCancelledDuringEmptyCompletion() {
    AtomicBoolean completed = new AtomicBoolean();
    SpringWebfluxClientTelemetry telemetry =
        SpringWebfluxClientTelemetry.builder(testing.getOpenTelemetry()).build();
    ClientRequest request =
        ClientRequest.create(HttpMethod.GET, URI.create(EMPTY_EXCHANGE_URL)).build();

    telemetry
        .createFilterAndRegisterReactorHook()
        .filter(request, ignored -> Mono.empty())
        .subscribe(
            new CoreSubscriber<ClientResponse>() {
              private Subscription subscription;

              @Override
              public void onSubscribe(Subscription subscription) {
                this.subscription = subscription;
                subscription.request(1);
              }

              @Override
              public void onNext(ClientResponse response) {
                throw new AssertionError("Unexpected response");
              }

              @Override
              public void onError(Throwable error) {
                throw new AssertionError(error);
              }

              @Override
              public void onComplete() {
                subscription.cancel();
                completed.set(true);
              }
            });

    assertThat(completed).isTrue();
    assertEmptyExchangeTelemetry();
  }

  @Test
  void shouldPassClientResponsesToCustomExtractor() {
    AtomicInteger starts = new AtomicInteger();
    List<ClientResponse> responses = new ArrayList<>();
    List<Throwable> errors = new ArrayList<>();
    SpringWebfluxClientTelemetry telemetry =
        SpringWebfluxClientTelemetry.builder(testing.getOpenTelemetry())
            .addAttributesExtractor(
                new AttributesExtractor<ClientRequest, ClientResponse>() {
                  @Override
                  public void onStart(
                      AttributesBuilder attributes, Context parentContext, ClientRequest request) {
                    starts.incrementAndGet();
                  }

                  @Override
                  public void onEnd(
                      AttributesBuilder attributes,
                      Context context,
                      ClientRequest request,
                      @Nullable ClientResponse response,
                      @Nullable Throwable error) {
                    responses.add(response);
                    errors.add(error);
                  }
                })
            .build();
    ClientRequest request =
        ClientRequest.create(HttpMethod.GET, URI.create(EMPTY_EXCHANGE_URL)).build();
    ClientResponse response = ClientResponse.create(HttpStatus.NO_CONTENT).build();
    RuntimeException error = new RuntimeException("test");
    ExchangeFilterFunction filter = telemetry.createFilter();

    filter.filter(request, ignored -> Mono.just(response)).block();
    filter.filter(request, ignored -> Mono.empty()).block();
    assertThat(catchThrowable(() -> filter.filter(request, ignored -> Mono.error(error)).block()))
        .isSameAs(error);
    filter.filter(request, ignored -> Mono.never()).subscribe().dispose();

    assertThat(starts).hasValue(4);
    assertThat(responses).containsExactly(response, null, null, null);
    assertThat(responses.get(0)).isSameAs(response);
    assertThat(errors).containsExactly(null, null, error, null);
  }

  @Override
  protected boolean supportsUriTemplates() {
    return true;
  }

  @Override
  protected boolean includesBasePathInUriTemplate() {
    return testLatestDeps();
  }

  @Override
  protected String instrumentationScopeName() {
    return "io.opentelemetry.spring-webflux-5.3";
  }

  @Override
  protected boolean emitExperimentalTelemetry() {
    return Boolean.getBoolean("test.emitExperimentalTelemetry");
  }

  @Override
  protected WebClient.Builder instrument(WebClient.Builder builder) {
    SpringWebfluxClientTelemetryBuilder telemetryBuilder =
        SpringWebfluxClientTelemetry.builder(testing.getOpenTelemetry())
            .setRequestHeaders(AbstractHttpClientTest.TEST_HEADERS)
            .setResponseHeaders(AbstractHttpClientTest.TEST_HEADERS);
    Experimental.setEmitExperimentalTelemetry(telemetryBuilder, emitExperimentalTelemetry());
    SpringWebfluxClientTelemetry instrumentation = telemetryBuilder.build();
    return builder.filter(instrumentation.createFilterAndRegisterReactorHook());
  }
}
