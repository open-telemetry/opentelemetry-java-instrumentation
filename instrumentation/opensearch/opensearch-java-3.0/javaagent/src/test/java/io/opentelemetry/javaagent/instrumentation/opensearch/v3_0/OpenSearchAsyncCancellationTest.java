/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opensearch.v3_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.OPENSEARCH;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.IOException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockMakers;
import org.opensearch.client.Cancellable;
import org.opensearch.client.Request;
import org.opensearch.client.ResponseListener;
import org.opensearch.client.RestClient;
import org.opensearch.client.json.JsonpMapper;
import org.opensearch.client.json.jackson.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchAsyncClient;
import org.opensearch.client.opensearch.cluster.HealthResponse;
import org.opensearch.client.transport.Endpoint;
import org.opensearch.client.transport.OpenSearchTransport;
import org.opensearch.client.transport.TransportOptions;
import org.opensearch.client.transport.rest_client.RestClientTransport;

class OpenSearchAsyncCancellationTest {

  @RegisterExtension
  static final AgentInstrumentationExtension testing = AgentInstrumentationExtension.create();

  private static final ContextKey<String> CALLER_KEY = ContextKey.named("opensearch-caller");

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void cancellationReachesOriginalFuture(boolean mayInterruptIfRunning) throws IOException {
    CapturingTransport transport = new CapturingTransport();
    CompletableFuture<HealthResponse> result = requestWithCallback(transport);

    assertThat(result).isNotSameAs(transport.source);
    assertThat(testing.spans()).hasSize(1);
    try (Scope ignored = Context.root().with(CALLER_KEY, "cancelling-thread").makeCurrent()) {
      assertThat(result.cancel(mayInterruptIfRunning)).isTrue();
      assertThat(Context.current().get(CALLER_KEY)).isEqualTo("cancelling-thread");
    }

    assertThat(transport.source.cancelCalls).isEqualTo(1);
    assertThat(transport.source.mayInterruptIfRunning).isEqualTo(mayInterruptIfRunning);
    assertThat(transport.source.isCancelled()).isTrue();
    assertThat(result.isCancelled()).isTrue();
    assertThatThrownBy(result::join).isInstanceOf(CancellationException.class);
    assertThat(transport.source.complete(null)).isFalse();
    assertThat(transport.source.completeExceptionally(new IllegalStateException("late"))).isFalse();
    assertTrace(CancellationException.class);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void originalCompletionUsesCallerContext(boolean fail) throws IOException {
    CapturingTransport transport = new CapturingTransport();
    CompletableFuture<HealthResponse> result = requestWithCallback(transport);
    IllegalStateException failure = new IllegalStateException("request failed");

    try (Scope ignored = Context.root().with(CALLER_KEY, "completion-thread").makeCurrent()) {
      if (fail) {
        assertThat(transport.source.completeExceptionally(failure)).isTrue();
      } else {
        assertThat(transport.source.complete(null)).isTrue();
      }
      assertThat(Context.current().get(CALLER_KEY)).isEqualTo("completion-thread");
    }
    if (fail) {
      assertThatThrownBy(result::join).isInstanceOf(CompletionException.class).hasCause(failure);
    } else {
      assertThat(result.join()).isNull();
    }
    assertThat(transport.source.cancelCalls).isZero();
    assertTrace(fail ? IllegalStateException.class : null);
  }

  @Test
  @SuppressWarnings("deprecation") // supported OpenSearch Java 3.0 transport
  void restClientTransportCancellationReachesLowLevelRequest() throws Exception {
    // Inline mocking cannot retransform the agent's virtual-field additions to RestClient.
    RestClient restClient = mock(RestClient.class, withSettings().mockMaker(MockMakers.SUBCLASS));
    Cancellable cancellable =
        mock(Cancellable.class, withSettings().mockMaker(MockMakers.SUBCLASS));
    AtomicReference<ResponseListener> listener = new AtomicReference<>();
    when(restClient.performRequestAsync(any(Request.class), any(ResponseListener.class)))
        .thenAnswer(invocation -> {
          listener.set(invocation.getArgument(1));
          return cancellable;
        });

    try (OpenSearchTransport transport =
        new RestClientTransport(restClient, new JacksonJsonpMapper())) {
      CompletableFuture<HealthResponse> result = requestWithCallback(transport);

      assertThat(listener.get()).isNotNull();
      assertThat(result.cancel(true)).isTrue();
      verify(cancellable).cancel();
      assertThat(result.isCancelled()).isTrue();
      listener.get().onFailure(new IllegalStateException("late response"));
      assertTrace(CancellationException.class);
    }
  }

  private static CompletableFuture<HealthResponse> requestWithCallback(
      OpenSearchTransport transport) throws IOException {
    try (Scope ignored = Context.root().with(CALLER_KEY, "caller").makeCurrent()) {
      return testing.runWithSpan(
          "caller",
          () -> {
            CompletableFuture<HealthResponse> result =
                new OpenSearchAsyncClient(transport).cluster().health();
            result.whenComplete((response, error) -> {
              assertThat(Context.current().get(CALLER_KEY)).isEqualTo("caller");
              // Completion publishes only after the outgoing span has ended.
              assertThat(testing.spans())
                  .filteredOn(span -> span.getKind() == SpanKind.CLIENT)
                  .hasSize(1);
              testing.runWithSpan("callback", () -> {});
            });
            return result;
          });
    }
  }

  private static void assertTrace(Class<? extends Throwable> errorType) {
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("caller").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(errorType == null ? StatusData.unset() : StatusData.error())
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, OPENSEARCH),
                        equalTo(DB_OPERATION_NAME, "GET"),
                        equalTo(ERROR_TYPE, errorType == null ? null : errorType.getName())),
            span ->
                span.hasName("callback").hasKind(SpanKind.INTERNAL).hasParent(trace.getSpan(0))));
  }

  private static final class CapturingTransport implements OpenSearchTransport {
    private final RecordingFuture<HealthResponse> source = new RecordingFuture<>();

    @Override
    public <RequestT, ResponseT, ErrorT> ResponseT performRequest(
        RequestT request,
        Endpoint<RequestT, ResponseT, ErrorT> endpoint,
        TransportOptions options) {
      throw new UnsupportedOperationException();
    }

    @Override
    @SuppressWarnings("unchecked")
    public <RequestT, ResponseT, ErrorT> CompletableFuture<ResponseT> performRequestAsync(
        RequestT request,
        Endpoint<RequestT, ResponseT, ErrorT> endpoint,
        TransportOptions options) {
      return (CompletableFuture<ResponseT>) source;
    }

    @Override
    public JsonpMapper jsonpMapper() {
      return new JacksonJsonpMapper();
    }

    @Override
    public TransportOptions options() {
      return TransportOptions.builder().build();
    }

    @Override
    public void close() {}
  }

  private static final class RecordingFuture<T> extends CompletableFuture<T> {
    private int cancelCalls;
    private boolean mayInterruptIfRunning;

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
      cancelCalls++;
      this.mayInterruptIfRunning = mayInterruptIfRunning;
      return super.cancel(mayInterruptIfRunning);
    }
  }
}
