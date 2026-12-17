/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.spring.webflux.client.AbstractSpringWebfluxClientInstrumentationTest;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.internal.Experimental;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import java.net.URI;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.reactivestreams.Subscription;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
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

  @Override
  protected String instrumentationScopeName() {
    return "io.opentelemetry.spring-webflux-5.3";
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
