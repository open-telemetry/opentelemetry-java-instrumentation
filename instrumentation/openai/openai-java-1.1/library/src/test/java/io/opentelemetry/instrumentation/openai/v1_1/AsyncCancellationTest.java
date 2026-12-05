/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.openai.client.OpenAIClientAsync;
import com.openai.core.RequestOptions;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.embeddings.EmbeddingCreateParams;
import com.openai.models.responses.Response;
import com.openai.models.responses.ResponseCreateParams;
import com.openai.services.async.ResponseServiceAsync;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.openai.v3_0.OpenAi3TestHelper;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.lang.reflect.Method;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.stream.Stream;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class AsyncCancellationTest {

  private static final ContextKey<String> KEY = ContextKey.named("test-value");

  @RegisterExtension
  private static final LibraryInstrumentationExtension testing =
      LibraryInstrumentationExtension.create();

  private enum Operation {
    CHAT,
    EMBEDDINGS,
    RESPONSES
  }

  private static Stream<Arguments> cancellations() {
    return Stream.of(Operation.values())
        .flatMap(operation ->
            Stream.of(false, true)
                .flatMap(explicitOptions ->
                    Stream.of(false, true)
                        .map(interrupt -> Arguments.of(operation, explicitOptions, interrupt))));
  }

  @ParameterizedTest
  @MethodSource("cancellations")
  @SuppressWarnings("Interruption") // Verify that both cancellation flags reach the SDK future.
  void callerCancellation(
      Operation operation, boolean explicitOptions, boolean mayInterruptIfRunning) {
    TrackingFuture<Object> source = new TrackingFuture<>(false);
    CompletableFuture<?> result = start(operation, source, explicitOptions);
    CompletableFuture<?> callback = observe(result);

    try (Scope ignored = Context.root().with(KEY, "canceller").makeCurrent()) {
      assertThat(result.cancel(mayInterruptIfRunning)).isTrue();
      assertThat(Context.current().get(KEY)).isEqualTo("canceller");
    }

    assertThat(source.interrupt).isEqualTo(mayInterruptIfRunning);
    assertThat(source.isCancelled()).isTrue();
    assertThat(result.isCancelled()).isTrue();
    assertThatThrownBy(result::join).isInstanceOf(CancellationException.class);
    assertThat(callback.isDone()).isTrue();
    assertTraces();
  }

  @ParameterizedTest
  @MethodSource("cancellations")
  @SuppressWarnings("Interruption") // Verify that both cancellation flags reach the SDK future.
  void rejectedCancellation(
      Operation operation, boolean explicitOptions, boolean mayInterruptIfRunning) {
    TrackingFuture<Object> source = new TrackingFuture<>(true);
    CompletableFuture<?> result = start(operation, source, explicitOptions);
    CompletableFuture<?> callback = observe(result);

    assertThat(result.cancel(mayInterruptIfRunning)).isFalse();
    assertThat(source.interrupt).isEqualTo(mayInterruptIfRunning);
    assertThat(source.isDone()).isFalse();
    assertThat(result.isDone()).isFalse();
    assertThat(testing.spans()).hasSize(1);

    IllegalStateException failure = new IllegalStateException("request failed");
    try (Scope ignored = Context.root().with(KEY, "completion").makeCurrent()) {
      source.completeExceptionally(failure);
      assertThat(Context.current().get(KEY)).isEqualTo("completion");
    }

    assertThatThrownBy(result::join).isInstanceOf(CompletionException.class).hasCause(failure);
    assertThat(result.isCancelled()).isFalse();
    assertThat(callback.isDone()).isTrue();
    assertTraces();
  }

  @ParameterizedTest
  @EnumSource(Operation.class)
  void sourceCancellation(Operation operation) {
    TrackingFuture<Object> source = new TrackingFuture<>(false);
    CompletableFuture<?> result = start(operation, source, false);
    CompletableFuture<?> callback = observe(result);

    source.cancel(false);

    assertThat(result.isCancelled()).isTrue();
    assertThatThrownBy(result::join).isInstanceOf(CancellationException.class);
    assertThat(callback.isDone()).isTrue();
    assertTraces();
  }

  private static CompletableFuture<?> start(
      Operation operation, CompletableFuture<Object> source, boolean explicitOptions) {
    OpenAIClientAsync delegate = mock(OpenAIClientAsync.class, RETURNS_DEEP_STUBS);
    when(delegate.chat().completions().create(any(ChatCompletionCreateParams.class), any()))
        .thenAnswer(invocation -> source);
    when(delegate.embeddings().create(any(EmbeddingCreateParams.class), any()))
        .thenAnswer(invocation -> source);
    when(delegate.responses().create(any(ResponseCreateParams.class), any()))
        .thenAnswer(invocation -> source);
    OpenAIClientAsync client =
        OpenAITelemetry.create(testing.getOpenTelemetry()).instrument(delegate);
    return testing.runWithSpan(
        "parent",
        () -> {
          try (Scope ignored = Context.current().with(KEY, "caller").makeCurrent()) {
            switch (operation) {
              case CHAT:
                ChatCompletionCreateParams chat =
                    ChatCompletionCreateParams.builder()
                        .model("test-model")
                        .addUserMessage("hi")
                        .build();
                return explicitOptions
                    ? client.chat().completions().create(chat, RequestOptions.none())
                    : client.chat().completions().create(chat);
              case EMBEDDINGS:
                EmbeddingCreateParams embeddings =
                    EmbeddingCreateParams.builder().model("test-model").input("hi").build();
                return explicitOptions
                    ? client.embeddings().create(embeddings, RequestOptions.none())
                    : client.embeddings().create(embeddings);
              case RESPONSES:
                ResponseCreateParams responses =
                    ResponseCreateParams.builder().model("test-model").input("hi").build();
                return explicitOptions
                    ? client.responses().create(responses, RequestOptions.none())
                    : client.responses().create(responses);
            }
            throw new AssertionError(operation);
          }
        });
  }

  private static CompletableFuture<?> observe(CompletableFuture<?> result) {
    return result.whenComplete((value, error) ->
        testing.runWithSpan(
            "callback", () -> assertThat(Context.current().get(KEY)).isEqualTo("caller")));
  }

  private static void assertTraces() {
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span ->
                span.hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatusSatisfying(status -> status.hasCode(StatusCode.ERROR)),
            span ->
                span.hasName("callback")
                    .hasParent(trace.getSpan(0))
                    .hasStatusSatisfying(status -> status.hasCode(StatusCode.UNSET))));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void structuredCancellationMatchesSdk(boolean explicitOptions)
      throws ReflectiveOperationException {
    assumeTrue(testLatestDeps());
    ResponseCreateParams params =
        ResponseCreateParams.builder().model("test-model").input("hi").build();
    Object structured =
        ResponseCreateParams.Builder.class
            .getMethod("text", Class.class)
            .invoke(params.toBuilder(), OpenAi3TestHelper.Answer.class);
    structured = structured.getClass().getMethod("build").invoke(structured);
    Method create =
        explicitOptions
            ? ResponseServiceAsync.class.getMethod(
                "create", structured.getClass(), RequestOptions.class)
            : ResponseServiceAsync.class.getMethod("create", structured.getClass());
    Object[] args =
        explicitOptions
            ? new Object[] {structured, RequestOptions.none()}
            : new Object[] {structured};
    CompletableFuture<Response> source = new CompletableFuture<>();
    ResponseServiceAsync delegate = mock(ResponseServiceAsync.class, CALLS_REAL_METHODS);
    when(delegate.create(any(ResponseCreateParams.class), any())).thenReturn(source);
    CompletableFuture<?> sdkResult = (CompletableFuture<?>) create.invoke(delegate, args);
    assertThat(sdkResult.cancel(false)).isTrue();
    assertThat(source.isDone()).isFalse();

    OpenAIClientAsync rawClient = mock(OpenAIClientAsync.class);
    when(rawClient.responses()).thenReturn(delegate);
    OpenAIClientAsync client =
        OpenAITelemetry.create(testing.getOpenTelemetry()).instrument(rawClient);
    CompletableFuture<?> result = (CompletableFuture<?>) create.invoke(client.responses(), args);
    assertThat(result.cancel(false)).isTrue();
    assertThat(source.isDone()).isFalse();
    assertThat(testing.spans()).isEmpty();

    source.completeExceptionally(new IllegalStateException("request failed"));
    assertThat(result.isCancelled()).isTrue();
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasKind(SpanKind.CLIENT)
                .hasNoParent()
                .hasStatusSatisfying(status -> status.hasCode(StatusCode.ERROR))));
  }

  private static final class TrackingFuture<T> extends CompletableFuture<T> {
    private final boolean rejectCancellation;
    private Boolean interrupt;

    private TrackingFuture(boolean rejectCancellation) {
      this.rejectCancellation = rejectCancellation;
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
      interrupt = mayInterruptIfRunning;
      return !rejectCancellation && super.cancel(mayInterruptIfRunning);
    }
  }
}
