/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsSpanEvents;
import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeSchemaUrl;
import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.EventIncubatingAttributes.EVENT_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_PROVIDER_NAME;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_FREQUENCY_PENALTY;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_MAX_TOKENS;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_MODEL;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_PRESENCE_PENALTY;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_SEED;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_STOP_SEQUENCES;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_STREAM;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_TEMPERATURE;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_TOP_P;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_RESPONSE_FINISH_REASONS;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_RESPONSE_ID;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_RESPONSE_MODEL;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_TOKEN_TYPE;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_USAGE_CACHE_READ_INPUT_TOKENS;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_USAGE_INPUT_TOKENS;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_USAGE_OUTPUT_TOKENS;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_USAGE_REASONING_OUTPUT_TOKENS;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GenAiOperationNameIncubatingValues.CHAT;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GenAiProviderNameIncubatingValues.OPENAI;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GenAiTokenTypeIncubatingValues.INPUT;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GenAiTokenTypeIncubatingValues.OUTPUT;
import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import com.openai.client.OpenAIClient;
import com.openai.client.OpenAIClientAsync;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.client.okhttp.OpenAIOkHttpClientAsync;
import com.openai.core.JsonObject;
import com.openai.core.JsonValue;
import com.openai.core.http.AsyncStreamResponse;
import com.openai.core.http.StreamResponse;
import com.openai.errors.OpenAIIoException;
import com.openai.models.FunctionDefinition;
import com.openai.models.FunctionParameters;
import com.openai.models.ResponseFormatText;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionAssistantMessageParam;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionDeveloperMessageParam;
import com.openai.models.chat.completions.ChatCompletionMessageParam;
import com.openai.models.chat.completions.ChatCompletionMessageToolCall;
import com.openai.models.chat.completions.ChatCompletionStreamOptions;
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam;
import com.openai.models.chat.completions.ChatCompletionTool;
import com.openai.models.chat.completions.ChatCompletionToolMessageParam;
import com.openai.models.chat.completions.ChatCompletionUserMessageParam;
import com.openai.services.async.chat.ChatCompletionServiceAsync;
import com.openai.services.blocking.chat.ChatCompletionService;
import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.openai.TestHelper;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.sdk.testing.assertj.LogRecordDataAssert;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.semconv.SchemaUrls;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

@SuppressWarnings("deprecation") // using deprecated semconv
public abstract class AbstractChatTest extends AbstractOpenAiTest {

  protected static final String TEST_CHAT_MODEL = "gpt-4o-mini";
  protected static final String TEST_CHAT_RESPONSE_MODEL = "gpt-4o-mini-2024-07-18";
  protected static final String TEST_CHAT_INPUT =
      "Answer in up to 3 words: Which ocean contains Bouvet Island?";

  protected static SpanDataAssert assertChatSpan(SpanDataAssert span) {
    return span.hasName("chat " + TEST_CHAT_MODEL)
        .hasKind(SpanKind.CLIENT)
        .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_37_0));
  }

  protected static List<ChatCompletion.Choice> choices(ChatCompletion completion) {
    return completion._choices().asKnown().orElse(emptyList());
  }

  protected static List<ChatCompletionChunk.Choice> choices(ChatCompletionChunk chunk) {
    return chunk._choices().asKnown().orElse(emptyList());
  }

  protected static Optional<String> messageContent(ChatCompletion.Choice choice) {
    return choice._message().asKnown().flatMap(message -> message._content().asKnown());
  }

  protected static List<ChatCompletionMessageToolCall> messageToolCalls(
      ChatCompletion.Choice choice) {
    return choice
        ._message()
        .asKnown()
        .flatMap(message -> message._toolCalls().asKnown())
        .orElse(emptyList());
  }

  protected static Optional<String> chunkContent(ChatCompletionChunk.Choice.Delta delta) {
    return delta._content().asKnown();
  }

  protected static Optional<String> chunkContent(ChatCompletionChunk.Choice choice) {
    return choice._delta().asKnown().flatMap(AbstractChatTest::chunkContent);
  }

  protected static Optional<String> chunkContent(ChatCompletionChunk chunk) {
    return choices(chunk).stream().findFirst().flatMap(AbstractChatTest::chunkContent);
  }

  private static List<ChatCompletionChunk.Choice.Delta.ToolCall> deltaToolCalls(
      ChatCompletionChunk chunk) {
    return choices(chunk).stream()
        .findFirst()
        .flatMap(choice -> choice._delta().asKnown())
        .flatMap(delta -> delta._toolCalls().asKnown())
        .orElse(emptyList());
  }

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  protected ChatCompletion doCompletions(ChatCompletionCreateParams params) {
    return doCompletions(params, getClient(), getClientAsync());
  }

  protected ChatCompletion doCompletions(
      ChatCompletionCreateParams params, OpenAIClient client, OpenAIClientAsync clientAsync) {
    switch (testType) {
      case SYNC:
        return client.chat().completions().create(params);
      case SYNC_FROM_ASYNC:
        return clientAsync.sync().chat().completions().create(params);
      case ASYNC:
      case ASYNC_FROM_SYNC:
        OpenAIClientAsync cl = testType == TestType.ASYNC ? clientAsync : client.async();
        try {
          return cl.chat()
              .completions()
              .create(params)
              .thenApply(res -> {
                assertThat(Span.fromContextOrNull(Context.current())).isNull();
                return res;
              })
              .join();
        } catch (CompletionException e) {
          if (e.getCause() instanceof OpenAIIoException) {
            throw ((OpenAIIoException) e.getCause());
          }
          throw e;
        }
    }
    throw new AssertionError();
  }

  protected List<ChatCompletionChunk> doCompletionsStreaming(ChatCompletionCreateParams params) {
    return doCompletionsStreaming(params, getClient(), getClientAsync());
  }

  protected List<ChatCompletionChunk> doCompletionsStreaming(
      ChatCompletionCreateParams params, OpenAIClient client, OpenAIClientAsync clientAsync) {
    switch (testType) {
      case SYNC:
        try (StreamResponse<ChatCompletionChunk> result =
            client.chat().completions().createStreaming(params)) {
          return result.stream().collect(toList());
        }
      case SYNC_FROM_ASYNC:
        try (StreamResponse<ChatCompletionChunk> result =
            clientAsync.sync().chat().completions().createStreaming(params)) {
          return result.stream().collect(toList());
        }
      case ASYNC:
      case ASYNC_FROM_SYNC:
        {
          OpenAIClientAsync cl = testType == TestType.ASYNC ? clientAsync : client.async();
          AsyncStreamResponse<ChatCompletionChunk> stream =
              cl.chat().completions().createStreaming(params);
          List<ChatCompletionChunk> result = new ArrayList<>();
          stream.subscribe(result::add);
          try {
            stream.onCompleteFuture().join();
          } catch (CompletionException e) {
            if (e.getCause() instanceof OpenAIIoException) {
              throw ((OpenAIIoException) e.getCause());
            }
            throw e;
          }
          return result;
        }
    }
    throw new AssertionError();
  }

  @Test
  void basic() {
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .build();

    ChatCompletion response = doCompletions(params);
    String content = "Atlantic Ocean";
    assertThat(messageContent(choices(response).get(0))).hasValue(content);

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("stop")),
                            equalTo(GEN_AI_USAGE_INPUT_TOKENS, 22L),
                            equalTo(GEN_AI_USAGE_OUTPUT_TOKENS, 2L)))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_37_0))
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, recording.getPort()),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL))),
            metric ->
                metric
                    .hasName("gen_ai.client.token.usage")
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_37_0))
                    .hasHistogramPointsSatisfying(
                        point ->
                            point
                                .hasSum(22.0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, INPUT)),
                        point ->
                            point
                                .hasSum(2.0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, OUTPUT))));

    SpanContext spanCtx = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting()
        .waitAndAssertLogRecords(
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.user.message"))
                    .hasSpanContext(spanCtx)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_37_0))
                    .hasBody(Value.of(KeyValue.of("content", Value.of(TEST_CHAT_INPUT)))),
            log -> {
              log.hasAttributesSatisfyingExactly(
                      equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                  .hasSpanContext(spanCtx)
                  .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_37_0))
                  .hasBody(
                      Value.of(
                          KeyValue.of("finish_reason", Value.of("stop")),
                          KeyValue.of("index", Value.of(0)),
                          KeyValue.of(
                              "message", Value.of(KeyValue.of("content", Value.of(content))))));
            });
  }

  @ParameterizedTest
  @MethodSource("withOptionsCases")
  void withOptions(
      Function<OpenAIClient, ChatCompletionService> sync,
      Function<OpenAIClientAsync, ChatCompletionServiceAsync> async) {
    // withOptions was added in SDK 2.x
    assumeTrue(testLatestDeps());
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .build();

    ChatCompletion response =
        call(
            client -> sync.apply(client).create(params),
            client -> async.apply(client).create(params));

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            equalTo(
                                GEN_AI_RESPONSE_ID,
                                response._id().asKnown().orElseThrow(AssertionError::new)),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("stop")),
                            equalTo(GEN_AI_USAGE_INPUT_TOKENS, 22L),
                            equalTo(GEN_AI_USAGE_OUTPUT_TOKENS, 2L)))));
  }

  private static Stream<Arguments> withOptionsCases() {
    return Stream.of(
        argumentSet(
            "client",
            (Function<OpenAIClient, ChatCompletionService>)
                client -> testHelper.withoutRetries(client).chat().completions(),
            (Function<OpenAIClientAsync, ChatCompletionServiceAsync>)
                client -> testHelper.withoutRetries(client).chat().completions()),
        argumentSet(
            "chat service",
            (Function<OpenAIClient, ChatCompletionService>)
                client -> testHelper.withoutRetries(client.chat()).completions(),
            (Function<OpenAIClientAsync, ChatCompletionServiceAsync>)
                client -> testHelper.withoutRetries(client.chat()).completions()),
        argumentSet(
            "chat completion service",
            (Function<OpenAIClient, ChatCompletionService>)
                client -> testHelper.withoutRetries(client.chat().completions()),
            (Function<OpenAIClientAsync, ChatCompletionServiceAsync>)
                client -> testHelper.withoutRetries(client.chat().completions())));
  }

  @ParameterizedTest
  @MethodSource("withOptionsBaseUrlCases")
  void withOptionsBaseUrl(
      Function<OpenAIClient, ChatCompletionService> sync,
      Function<OpenAIClientAsync, ChatCompletionServiceAsync> async) {
    // withOptions was added in SDK 2.x
    assumeTrue(testLatestDeps());
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .build();

    ChatCompletion response =
        call(
            client -> sync.apply(client).create(params),
            client -> async.apply(client).create(params));

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "127.0.0.1"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            equalTo(
                                GEN_AI_RESPONSE_ID,
                                response._id().asKnown().orElseThrow(AssertionError::new)),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("stop")),
                            equalTo(GEN_AI_USAGE_INPUT_TOKENS, 22L),
                            equalTo(GEN_AI_USAGE_OUTPUT_TOKENS, 2L)))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "127.0.0.1"),
                                equalTo(SERVER_PORT, recording.getPort()),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL))));
  }

  private static Stream<Arguments> withOptionsBaseUrlCases() {
    // same server as the default base URL, reached through a different address
    return Stream.of(
        argumentSet(
            "client",
            (Function<OpenAIClient, ChatCompletionService>)
                client -> testHelper.withBaseUrl(client, loopbackBaseUrl()).chat().completions(),
            (Function<OpenAIClientAsync, ChatCompletionServiceAsync>)
                client -> testHelper.withBaseUrl(client, loopbackBaseUrl()).chat().completions()),
        argumentSet(
            "chat completion service",
            (Function<OpenAIClient, ChatCompletionService>)
                client -> testHelper.withBaseUrl(client.chat().completions(), loopbackBaseUrl()),
            (Function<OpenAIClientAsync, ChatCompletionServiceAsync>)
                client -> testHelper.withBaseUrl(client.chat().completions(), loopbackBaseUrl())));
  }

  private static String loopbackBaseUrl() {
    return "http://127.0.0.1:" + recording.getPort();
  }

  @Test
  void testDeveloperMessage() {
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(
                asList(
                    createDeveloperMessage(
                        "You are an assistant which just answers every query with tomato"),
                    createUserMessage("Say something")))
            .model(TEST_CHAT_MODEL)
            .build();

    ChatCompletion response = doCompletions(params);
    String content = "Tomato.";
    assertThat(messageContent(choices(response).get(0))).hasValue(content);

    SpanContext spanCtx = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting()
        .waitAndAssertLogRecords(
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.system.message"))
                    .hasSpanContext(spanCtx)
                    .hasBody(
                        Value.of(
                            KeyValue.of("role", Value.of("developer")),
                            KeyValue.of(
                                "content",
                                Value.of(
                                    "You are an assistant which just answers every query with tomato")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.user.message"))
                    .hasSpanContext(spanCtx)
                    .hasBody(Value.of(KeyValue.of("content", Value.of("Say something")))),
            log -> {
              log.hasAttributesSatisfyingExactly(
                      equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                  .hasSpanContext(spanCtx)
                  .hasBody(
                      Value.of(
                          KeyValue.of("finish_reason", Value.of("stop")),
                          KeyValue.of("index", Value.of(0)),
                          KeyValue.of(
                              "message", Value.of(KeyValue.of("content", Value.of(content))))));
            });
  }

  @Test
  void allTheClientOptions() {
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .frequencyPenalty(0.0)
            .maxCompletionTokens(100)
            .presencePenalty(0.0)
            .temperature(1.0)
            .topP(1.0)
            .stopOfStrings(singletonList("foo"))
            .seed(100L)
            .responseFormat(ResponseFormatText.builder().build())
            .build();

    ChatCompletion response = doCompletions(params);
    String content = "Southern Ocean.";
    assertThat(messageContent(choices(response).get(0))).hasValue(content);

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            equalTo(GEN_AI_REQUEST_SEED, 100L),
                            equalTo(GEN_AI_REQUEST_FREQUENCY_PENALTY, 0.0),
                            equalTo(GEN_AI_REQUEST_MAX_TOKENS, 100L),
                            equalTo(GEN_AI_REQUEST_PRESENCE_PENALTY, 0.0),
                            equalTo(GEN_AI_REQUEST_STOP_SEQUENCES, singletonList("foo")),
                            equalTo(GEN_AI_REQUEST_TEMPERATURE, 1.0),
                            equalTo(GEN_AI_REQUEST_TOP_P, 1.0),
                            satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("stop")),
                            equalTo(GEN_AI_USAGE_INPUT_TOKENS, 22L),
                            equalTo(GEN_AI_USAGE_CACHE_READ_INPUT_TOKENS, 0L),
                            equalTo(GEN_AI_USAGE_OUTPUT_TOKENS, 3L),
                            equalTo(GEN_AI_USAGE_REASONING_OUTPUT_TOKENS, 0L)))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, recording.getPort()),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL))),
            metric ->
                metric
                    .hasName("gen_ai.client.token.usage")
                    .hasHistogramPointsSatisfying(
                        point ->
                            point
                                .hasSum(22.0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, INPUT)),
                        point ->
                            point
                                .hasSum(3.0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, OUTPUT))));

    SpanContext spanCtx = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting()
        .waitAndAssertLogRecords(
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.user.message"))
                    .hasSpanContext(spanCtx)
                    .hasBody(Value.of(KeyValue.of("content", Value.of(TEST_CHAT_INPUT)))),
            log -> {
              log.hasAttributesSatisfyingExactly(
                      equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                  .hasSpanContext(spanCtx)
                  .hasBody(
                      Value.of(
                          KeyValue.of("finish_reason", Value.of("stop")),
                          KeyValue.of("index", Value.of(0)),
                          KeyValue.of(
                              "message", Value.of(KeyValue.of("content", Value.of(content))))));
            });
  }

  @Test
  void multipleChoices() {
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .n(2)
            .build();

    ChatCompletion response = doCompletions(params);
    String content1 = "South Atlantic Ocean.";
    assertThat(messageContent(choices(response).get(0))).hasValue(content1);
    String content2 = "Atlantic Ocean.";
    assertThat(messageContent(choices(response).get(1))).hasValue(content2);

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, asList("stop", "stop")),
                            equalTo(GEN_AI_USAGE_INPUT_TOKENS, 22L),
                            equalTo(GEN_AI_USAGE_CACHE_READ_INPUT_TOKENS, 0L),
                            equalTo(GEN_AI_USAGE_OUTPUT_TOKENS, 7L),
                            equalTo(GEN_AI_USAGE_REASONING_OUTPUT_TOKENS, 0L)))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, recording.getPort()),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL))),
            metric ->
                metric
                    .hasName("gen_ai.client.token.usage")
                    .hasHistogramPointsSatisfying(
                        point ->
                            point
                                .hasSum(22.0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, INPUT)),
                        point ->
                            point
                                .hasSum(7.0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, OUTPUT))));

    SpanContext spanCtx = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting()
        .waitAndAssertLogRecords(
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.user.message"))
                    .hasSpanContext(spanCtx)
                    .hasBody(Value.of(KeyValue.of("content", Value.of(TEST_CHAT_INPUT)))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                    .hasSpanContext(spanCtx)
                    .hasBody(
                        Value.of(
                            KeyValue.of("finish_reason", Value.of("stop")),
                            KeyValue.of("index", Value.of(0)),
                            KeyValue.of(
                                "message", Value.of(KeyValue.of("content", Value.of(content1)))))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                    .hasSpanContext(spanCtx)
                    .hasBody(
                        Value.of(
                            KeyValue.of("finish_reason", Value.of("stop")),
                            KeyValue.of("index", Value.of(1)),
                            KeyValue.of(
                                "message", Value.of(KeyValue.of("content", Value.of(content2)))))));
  }

  @Test
  void toolCalls() {
    List<ChatCompletionMessageParam> chatMessages = new ArrayList<>();
    chatMessages.add(createSystemMessage("You are a helpful assistant providing weather updates."));
    chatMessages.add(createUserMessage("What is the weather in New York City and London?"));

    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(chatMessages)
            .model(TEST_CHAT_MODEL)
            .addTool(buildGetWeatherToolDefinition())
            .build();

    ChatCompletion response = doCompletions(params);

    assertThat(messageContent(choices(response).get(0))).isEmpty();

    List<ChatCompletionMessageToolCall> toolCalls = messageToolCalls(choices(response).get(0));
    assertThat(toolCalls).hasSize(2);
    String newYorkCallId =
        toolCalls.stream()
            .filter(call -> testHelper.arguments(call).contains("New York"))
            .map(call -> testHelper.id(call))
            .findFirst()
            .get();
    String londonCallId =
        toolCalls.stream()
            .filter(call -> testHelper.arguments(call).contains("London"))
            .map(call -> testHelper.id(call))
            .findFirst()
            .get();

    assertThat(newYorkCallId).startsWith("call_");
    assertThat(londonCallId).startsWith("call_");

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("tool_calls")),
                            equalTo(GEN_AI_USAGE_INPUT_TOKENS, 67L),
                            equalTo(GEN_AI_USAGE_CACHE_READ_INPUT_TOKENS, 0L),
                            equalTo(GEN_AI_USAGE_OUTPUT_TOKENS, 46L),
                            equalTo(GEN_AI_USAGE_REASONING_OUTPUT_TOKENS, 0L)))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, recording.getPort()),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL))),
            metric ->
                metric
                    .hasName("gen_ai.client.token.usage")
                    .hasHistogramPointsSatisfying(
                        point ->
                            point
                                .hasSum(67)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, INPUT)),
                        point ->
                            point
                                .hasSum(46.0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, OUTPUT))));

    SpanContext spanCtx = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting()
        .waitAndAssertLogRecords(
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.system.message"))
                    .hasSpanContext(spanCtx)
                    .hasBody(
                        Value.of(
                            KeyValue.of(
                                "content",
                                Value.of(
                                    "You are a helpful assistant providing weather updates.")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.user.message"))
                    .hasSpanContext(spanCtx)
                    .hasBody(
                        Value.of(
                            KeyValue.of(
                                "content",
                                Value.of("What is the weather in New York City and London?")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                    .hasSpanContext(spanCtx)
                    .hasBody(
                        Value.of(
                            KeyValue.of("finish_reason", Value.of("tool_calls")),
                            KeyValue.of("index", Value.of(0)),
                            KeyValue.of(
                                "message",
                                Value.of(
                                    KeyValue.of(
                                        "tool_calls",
                                        Value.of(
                                            Value.of(
                                                KeyValue.of(
                                                    "function",
                                                    Value.of(
                                                        KeyValue.of(
                                                            "name", Value.of("get_weather")),
                                                        KeyValue.of(
                                                            "arguments",
                                                            Value.of(
                                                                "{\"location\": \"New York City\"}")))),
                                                KeyValue.of("id", Value.of(newYorkCallId)),
                                                KeyValue.of("type", Value.of("function"))),
                                            Value.of(
                                                KeyValue.of(
                                                    "function",
                                                    Value.of(
                                                        KeyValue.of(
                                                            "name", Value.of("get_weather")),
                                                        KeyValue.of(
                                                            "arguments",
                                                            Value.of(
                                                                "{\"location\": \"London\"}")))),
                                                KeyValue.of("id", Value.of(londonCallId)),
                                                KeyValue.of("type", Value.of("function"))))))))));

    getTesting().clearData();

    ChatCompletionMessageParam assistantMessage = createAssistantMessage(toolCalls);

    chatMessages.add(assistantMessage);
    chatMessages.add(createToolMessage("25 degrees and sunny", newYorkCallId));
    chatMessages.add(createToolMessage("15 degrees and raining", londonCallId));

    ChatCompletion fullCompletion =
        getClient()
            .chat()
            .completions()
            .create(
                ChatCompletionCreateParams.builder()
                    .messages(chatMessages)
                    .model(TEST_CHAT_MODEL)
                    .build());

    ChatCompletion.Choice finalChoice = choices(fullCompletion).get(0);
    String finalAnswer = messageContent(finalChoice).orElse(null);

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("stop")),
                            equalTo(GEN_AI_USAGE_INPUT_TOKENS, 99L),
                            equalTo(GEN_AI_USAGE_CACHE_READ_INPUT_TOKENS, 0L),
                            equalTo(GEN_AI_USAGE_OUTPUT_TOKENS, 25L),
                            equalTo(GEN_AI_USAGE_REASONING_OUTPUT_TOKENS, 0L)))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, recording.getPort()),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL))),
            metric ->
                metric
                    .hasName("gen_ai.client.token.usage")
                    .hasHistogramPointsSatisfying(
                        point ->
                            point
                                .hasSum(99)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, INPUT)),
                        point ->
                            point
                                .hasSum(25.0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, OUTPUT))));

    SpanContext spanCtx1 = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting()
        .waitAndAssertLogRecords(
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.system.message"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of(
                                "content",
                                Value.of(
                                    "You are a helpful assistant providing weather updates.")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.user.message"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of(
                                "content",
                                Value.of("What is the weather in New York City and London?")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.assistant.message"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of(
                                "tool_calls",
                                Value.of(
                                    Value.of(
                                        KeyValue.of(
                                            "function",
                                            Value.of(
                                                KeyValue.of("name", Value.of("get_weather")),
                                                KeyValue.of(
                                                    "arguments",
                                                    Value.of(
                                                        "{\"location\": \"New York City\"}")))),
                                        KeyValue.of("id", Value.of(newYorkCallId)),
                                        KeyValue.of("type", Value.of("function"))),
                                    Value.of(
                                        KeyValue.of(
                                            "function",
                                            Value.of(
                                                KeyValue.of("name", Value.of("get_weather")),
                                                KeyValue.of(
                                                    "arguments",
                                                    Value.of("{\"location\": \"London\"}")))),
                                        KeyValue.of("id", Value.of(londonCallId)),
                                        KeyValue.of("type", Value.of("function"))))))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.tool.message"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of("id", Value.of(newYorkCallId)),
                            KeyValue.of("content", Value.of("25 degrees and sunny")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.tool.message"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of("id", Value.of(londonCallId)),
                            KeyValue.of("content", Value.of("15 degrees and raining")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of("finish_reason", Value.of("stop")),
                            KeyValue.of("index", Value.of(0)),
                            KeyValue.of(
                                "message",
                                Value.of(KeyValue.of("content", Value.of(finalAnswer)))))));
  }

  @Test
  void connectionError() {
    OpenAIClient client =
        wrap(
            OpenAIOkHttpClient.builder()
                .baseUrl("http://localhost:9999/v5")
                .apiKey("testing")
                .maxRetries(0)
                .build());
    cleanup.deferCleanup(client::close);
    OpenAIClientAsync clientAsync =
        wrap(
            OpenAIOkHttpClientAsync.builder()
                .baseUrl("http://localhost:9999/v5")
                .apiKey("testing")
                .maxRetries(0)
                .build());
    cleanup.deferCleanup(clientAsync::close);

    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .build();

    Throwable thrown = catchThrowable(() -> doCompletions(params, client, clientAsync));
    assertThat(thrown).isInstanceOf(OpenAIIoException.class);

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasException(emitExceptionAsSpanEvents() ? thrown : null)
                        .hasAttributesSatisfyingExactly(
                            equalTo(ERROR_TYPE, OpenAIIoException.class.getName()),
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, 9999),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL)))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(ERROR_TYPE, OpenAIIoException.class.getName()),
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, 9999),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL))));

    SpanContext spanCtx = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting().waitAndAssertLogRecords(connectionErrorLogs(spanCtx, thrown));
  }

  @Test
  void stream() {
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .build();

    List<ChatCompletionChunk> chunks = doCompletionsStreaming(params);

    String fullMessage =
        chunks.stream()
            .map(AbstractChatTest::chunkContent)
            .filter(Optional::isPresent)
            .map(Optional::get)
            .collect(joining());

    String content = "Atlantic Ocean.";
    assertThat(fullMessage).isEqualTo(content);

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            equalTo(GEN_AI_REQUEST_STREAM, true),
                            satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("stop"))))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, recording.getPort()),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL))));

    SpanContext spanCtx = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting()
        .waitAndAssertLogRecords(
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.user.message"))
                    .hasSpanContext(spanCtx)
                    .hasBody(Value.of(KeyValue.of("content", Value.of(TEST_CHAT_INPUT)))),
            log -> {
              log.hasAttributesSatisfyingExactly(
                      equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                  .hasSpanContext(spanCtx)
                  .hasBody(
                      Value.of(
                          KeyValue.of("finish_reason", Value.of("stop")),
                          KeyValue.of("index", Value.of(0)),
                          KeyValue.of(
                              "message", Value.of(KeyValue.of("content", Value.of(content))))));
            });
  }

  @Test
  void streamClosedBeforeFinishReason() throws InterruptedException {
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .seed(20725)
            .build();

    Throwable thrown;
    switch (testType) {
      case SYNC:
      case SYNC_FROM_ASYNC:
        {
          OpenAIClient client = testType == TestType.SYNC ? getClient() : getClientAsync().sync();
          StreamResponse<ChatCompletionChunk> result =
              client.chat().completions().createStreaming(params);
          Iterator<ChatCompletionChunk> chunks = result.stream().iterator();
          chunks.next();
          chunks.next();
          thrown = catchThrowable(result::close);
          break;
        }
      case ASYNC:
      case ASYNC_FROM_SYNC:
        {
          OpenAIClientAsync client =
              testType == TestType.ASYNC ? getClientAsync() : getClient().async();
          AsyncStreamResponse<ChatCompletionChunk> stream =
              client.chat().completions().createStreaming(params);
          AtomicReference<Throwable> closeError = new AtomicReference<>();
          CountDownLatch closed = new CountDownLatch(1);
          AtomicInteger count = new AtomicInteger();
          stream.subscribe(chunk -> {
            if (count.incrementAndGet() == 2) {
              closeError.set(catchThrowable(stream::close));
              closed.countDown();
            }
          });
          assertThat(closed.await(30, SECONDS)).isTrue();
          thrown = closeError.get();
          break;
        }
      default:
        throw new AssertionError();
    }

    assertThat(thrown).isNull();

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            equalTo(GEN_AI_REQUEST_STREAM, true),
                            equalTo(GEN_AI_REQUEST_SEED, 20725),
                            satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("error"))))));
  }

  @Test
  void streamMalformedChoiceIndex() {
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .seed(19746)
            .build();

    List<ChatCompletionChunk> chunks = doCompletionsStreaming(params);

    assertThat(chunks).hasSize(2);
    assertThat(choices(chunks.get(0)).get(0)._index().asKnown().orElse(-1L)).isEqualTo(-1);
    assertThat(chunkContent(choices(chunks.get(0)).get(0))).hasValue("Atlantic Ocean.");

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    span.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(GEN_AI_OPERATION_NAME, CHAT),
                        equalTo(SERVER_ADDRESS, "localhost"),
                        equalTo(SERVER_PORT, recording.getPort()),
                        equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                        equalTo(GEN_AI_REQUEST_STREAM, true),
                        equalTo(GEN_AI_REQUEST_SEED, 19746),
                        satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                        equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                        equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("stop"))))));
  }

  @Test
  void streamWithoutResponseIdentity() {
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .seed(19747)
            .build();

    List<ChatCompletionChunk> chunks = doCompletionsStreaming(params);

    assertThat(chunks)
        .singleElement()
        .satisfies(chunk -> assertThat(chunkContent(chunk)).hasValue("Atlantic Ocean."));

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    span.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(GEN_AI_OPERATION_NAME, CHAT),
                        equalTo(SERVER_ADDRESS, "localhost"),
                        equalTo(SERVER_PORT, recording.getPort()),
                        equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                        equalTo(GEN_AI_REQUEST_STREAM, true),
                        equalTo(GEN_AI_REQUEST_SEED, 19747),
                        equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("stop"))))));
  }

  @Test
  void streamIncludeUsage() {
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .streamOptions(ChatCompletionStreamOptions.builder().includeUsage(true).build())
            .build();

    List<ChatCompletionChunk> chunks = doCompletionsStreaming(params);

    String fullMessage =
        chunks.stream()
            .map(AbstractChatTest::chunkContent)
            .filter(Optional::isPresent)
            .map(Optional::get)
            .collect(joining());

    String content = "South Atlantic Ocean";
    assertThat(fullMessage).isEqualTo(content);

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            equalTo(GEN_AI_REQUEST_STREAM, true),
                            satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("stop")),
                            equalTo(GEN_AI_USAGE_INPUT_TOKENS, 22L),
                            equalTo(GEN_AI_USAGE_CACHE_READ_INPUT_TOKENS, 0L),
                            equalTo(GEN_AI_USAGE_OUTPUT_TOKENS, 3L),
                            equalTo(GEN_AI_USAGE_REASONING_OUTPUT_TOKENS, 0L)))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, recording.getPort()),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL))),
            metric ->
                metric
                    .hasName("gen_ai.client.token.usage")
                    .hasHistogramPointsSatisfying(
                        point ->
                            point
                                .hasSum(22.0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, INPUT)),
                        point ->
                            point
                                .hasSum(3.0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                    equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                    equalTo(SERVER_ADDRESS, "localhost"),
                                    equalTo(SERVER_PORT, recording.getPort()),
                                    equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                    equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                                    equalTo(GEN_AI_TOKEN_TYPE, OUTPUT))));

    SpanContext spanCtx = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting()
        .waitAndAssertLogRecords(
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.user.message"))
                    .hasSpanContext(spanCtx)
                    .hasBody(Value.of(KeyValue.of("content", Value.of(TEST_CHAT_INPUT)))),
            log -> {
              log.hasAttributesSatisfyingExactly(
                      equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                  .hasSpanContext(spanCtx)
                  .hasBody(
                      Value.of(
                          KeyValue.of("finish_reason", Value.of("stop")),
                          KeyValue.of("index", Value.of(0)),
                          KeyValue.of(
                              "message", Value.of(KeyValue.of("content", Value.of(content))))));
            });
  }

  @Test
  void streamMultipleChoices() {
    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .n(2)
            .build();

    List<ChatCompletionChunk> chunks = doCompletionsStreaming(params);

    StringBuilder content1Builder = new StringBuilder();
    StringBuilder content2Builder = new StringBuilder();
    for (ChatCompletionChunk chunk : chunks) {
      if (choices(chunk).isEmpty()) {
        continue;
      }
      ChatCompletionChunk.Choice choice = choices(chunk).get(0);
      switch (choice._index().asKnown().orElse(-1L).intValue()) {
        case 0:
          content1Builder.append(chunkContent(choice).orElse(""));
          break;
        case 1:
          content2Builder.append(chunkContent(choice).orElse(""));
          break;
        default:
          // fallthrough
      }
    }

    String content1 = "Atlantic Ocean.";
    assertThat(content1Builder.toString()).isEqualTo(content1);
    String content2 = "South Atlantic Ocean.";
    assertThat(content2Builder.toString()).isEqualTo(content2);

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            equalTo(GEN_AI_REQUEST_STREAM, true),
                            satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, asList("stop", "stop"))))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, recording.getPort()),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL))));

    SpanContext spanCtx = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting()
        .waitAndAssertLogRecords(
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.user.message"))
                    .hasSpanContext(spanCtx)
                    .hasBody(Value.of(KeyValue.of("content", Value.of(TEST_CHAT_INPUT)))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                    .hasSpanContext(spanCtx)
                    .hasBody(
                        Value.of(
                            KeyValue.of("finish_reason", Value.of("stop")),
                            KeyValue.of("index", Value.of(0)),
                            KeyValue.of(
                                "message", Value.of(KeyValue.of("content", Value.of(content1)))))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                    .hasSpanContext(spanCtx)
                    .hasBody(
                        Value.of(
                            KeyValue.of("finish_reason", Value.of("stop")),
                            KeyValue.of("index", Value.of(1)),
                            KeyValue.of(
                                "message", Value.of(KeyValue.of("content", Value.of(content2)))))));
  }

  protected List<ChatCompletionMessageToolCall> getToolCalls(List<ChatCompletionChunk> chunks) {
    List<ChatCompletionMessageToolCall> toolCalls = new ArrayList<>();

    TestHelper.MessageToolCallBuilder currentToolCall = null;
    TestHelper.MessageToolCallBuilder.FunctionBuilder currentFunction = null;
    StringBuilder currentArgs = null;

    for (ChatCompletionChunk chunk : chunks) {
      List<ChatCompletionChunk.Choice.Delta.ToolCall> calls = deltaToolCalls(chunk);
      if (calls.isEmpty()) {
        continue;
      }
      for (ChatCompletionChunk.Choice.Delta.ToolCall call : calls) {
        String id = call._id().asKnown().orElse(null);
        if (id != null) {
          if (currentToolCall != null) {
            if (currentFunction != null && currentArgs != null) {
              currentFunction.arguments(currentArgs.toString());
              currentToolCall.function(currentFunction);
            }
            toolCalls.add(currentToolCall.build());
          }
          currentToolCall = testHelper.messageToolCallBuilder().id(id);
          currentFunction = testHelper.messageToolCallFunctionBuilder();
          currentArgs = new StringBuilder();
        }
        ChatCompletionChunk.Choice.Delta.ToolCall.Function function =
            call._function().asKnown().orElse(null);
        if (function != null && currentFunction != null) {
          function._name().asKnown().ifPresent(currentFunction::name);
        }
        if (function != null && currentArgs != null) {
          function._arguments().asKnown().ifPresent(currentArgs::append);
        }
      }
    }
    if (currentToolCall != null) {
      if (currentFunction != null && currentArgs != null) {
        currentFunction.arguments(currentArgs.toString());
        currentToolCall.function(currentFunction);
      }
      toolCalls.add(currentToolCall.build());
    }

    return toolCalls;
  }

  @Test
  void streamToolCalls() {
    List<ChatCompletionMessageParam> chatMessages = new ArrayList<>();
    chatMessages.add(createSystemMessage("You are a helpful assistant providing weather updates."));
    chatMessages.add(createUserMessage("What is the weather in New York City and London?"));

    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(chatMessages)
            .model(TEST_CHAT_MODEL)
            .addTool(buildGetWeatherToolDefinition())
            .build();

    List<ChatCompletionChunk> chunks = doCompletionsStreaming(params);

    List<ChatCompletionMessageToolCall> toolCalls = getToolCalls(chunks);

    String newYorkCallId =
        toolCalls.stream()
            .filter(call -> testHelper.arguments(call).contains("New York"))
            .map(call -> testHelper.id(call))
            .findFirst()
            .get();
    String londonCallId =
        toolCalls.stream()
            .filter(call -> testHelper.arguments(call).contains("London"))
            .map(call -> testHelper.id(call))
            .findFirst()
            .get();

    assertThat(newYorkCallId).startsWith("call_");
    assertThat(londonCallId).startsWith("call_");

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            equalTo(GEN_AI_REQUEST_STREAM, true),
                            satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(
                                GEN_AI_RESPONSE_FINISH_REASONS, singletonList("tool_calls"))))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, recording.getPort()),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL))));

    SpanContext spanCtx = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting()
        .waitAndAssertLogRecords(
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.system.message"))
                    .hasSpanContext(spanCtx)
                    .hasBody(
                        Value.of(
                            KeyValue.of(
                                "content",
                                Value.of(
                                    "You are a helpful assistant providing weather updates.")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.user.message"))
                    .hasSpanContext(spanCtx)
                    .hasBody(
                        Value.of(
                            KeyValue.of(
                                "content",
                                Value.of("What is the weather in New York City and London?")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                    .hasSpanContext(spanCtx)
                    .hasBody(
                        Value.of(
                            KeyValue.of("finish_reason", Value.of("tool_calls")),
                            KeyValue.of("index", Value.of(0)),
                            KeyValue.of(
                                "message",
                                Value.of(
                                    KeyValue.of(
                                        "tool_calls",
                                        Value.of(
                                            Value.of(
                                                KeyValue.of(
                                                    "function",
                                                    Value.of(
                                                        KeyValue.of(
                                                            "name", Value.of("get_weather")),
                                                        KeyValue.of(
                                                            "arguments",
                                                            Value.of(
                                                                "{\"location\": \"New York City\"}")))),
                                                KeyValue.of("id", Value.of(newYorkCallId)),
                                                KeyValue.of("type", Value.of("function"))),
                                            Value.of(
                                                KeyValue.of(
                                                    "function",
                                                    Value.of(
                                                        KeyValue.of(
                                                            "name", Value.of("get_weather")),
                                                        KeyValue.of(
                                                            "arguments",
                                                            Value.of(
                                                                "{\"location\": \"London\"}")))),
                                                KeyValue.of("id", Value.of(londonCallId)),
                                                KeyValue.of("type", Value.of("function"))))))))));

    getTesting().clearData();

    ChatCompletionMessageParam assistantMessage = createAssistantMessage(toolCalls);

    chatMessages.add(assistantMessage);
    chatMessages.add(createToolMessage("25 degrees and sunny", newYorkCallId));
    chatMessages.add(createToolMessage("15 degrees and raining", londonCallId));

    params =
        ChatCompletionCreateParams.builder()
            .messages(chatMessages)
            .model(TEST_CHAT_MODEL)
            .addTool(buildGetWeatherToolDefinition())
            .build();

    chunks = doCompletionsStreaming(params);

    String finalAnswer =
        chunks.stream()
            .map(AbstractChatTest::chunkContent)
            .filter(Optional::isPresent)
            .map(Optional::get)
            .collect(joining());

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasAttributesSatisfyingExactly(
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, recording.getPort()),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            equalTo(GEN_AI_REQUEST_STREAM, true),
                            satisfies(GEN_AI_RESPONSE_ID, val -> val.startsWith("chatcmpl-")),
                            equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL),
                            equalTo(GEN_AI_RESPONSE_FINISH_REASONS, singletonList("stop"))))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, recording.getPort()),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                                equalTo(GEN_AI_RESPONSE_MODEL, TEST_CHAT_RESPONSE_MODEL))));

    SpanContext spanCtx1 = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting()
        .waitAndAssertLogRecords(
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.system.message"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of(
                                "content",
                                Value.of(
                                    "You are a helpful assistant providing weather updates.")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.user.message"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of(
                                "content",
                                Value.of("What is the weather in New York City and London?")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.assistant.message"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of(
                                "tool_calls",
                                Value.of(
                                    Value.of(
                                        KeyValue.of(
                                            "function",
                                            Value.of(
                                                KeyValue.of("name", Value.of("get_weather")),
                                                KeyValue.of(
                                                    "arguments",
                                                    Value.of(
                                                        "{\"location\": \"New York City\"}")))),
                                        KeyValue.of("id", Value.of(newYorkCallId)),
                                        KeyValue.of("type", Value.of("function"))),
                                    Value.of(
                                        KeyValue.of(
                                            "function",
                                            Value.of(
                                                KeyValue.of("name", Value.of("get_weather")),
                                                KeyValue.of(
                                                    "arguments",
                                                    Value.of("{\"location\": \"London\"}")))),
                                        KeyValue.of("id", Value.of(londonCallId)),
                                        KeyValue.of("type", Value.of("function"))))))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.tool.message"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of("id", Value.of(newYorkCallId)),
                            KeyValue.of("content", Value.of("25 degrees and sunny")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                        equalTo(EVENT_NAME, "gen_ai.tool.message"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of("id", Value.of(londonCallId)),
                            KeyValue.of("content", Value.of("15 degrees and raining")))),
            log ->
                log.hasAttributesSatisfyingExactly(
                        equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.choice"))
                    .hasSpanContext(spanCtx1)
                    .hasBody(
                        Value.of(
                            KeyValue.of("finish_reason", Value.of("stop")),
                            KeyValue.of("index", Value.of(0)),
                            KeyValue.of(
                                "message",
                                Value.of(KeyValue.of("content", Value.of(finalAnswer)))))));
  }

  @Test
  void streamConnectionError() {
    OpenAIClient client =
        wrap(
            OpenAIOkHttpClient.builder()
                .baseUrl("http://localhost:9999/v5")
                .apiKey("testing")
                .maxRetries(0)
                .build());
    cleanup.deferCleanup(client::close);
    OpenAIClientAsync clientAsync =
        wrap(
            OpenAIOkHttpClientAsync.builder()
                .baseUrl("http://localhost:9999/v5")
                .apiKey("testing")
                .maxRetries(0)
                .build());
    cleanup.deferCleanup(clientAsync::close);

    ChatCompletionCreateParams params =
        ChatCompletionCreateParams.builder()
            .messages(singletonList(createUserMessage(TEST_CHAT_INPUT)))
            .model(TEST_CHAT_MODEL)
            .build();

    Throwable thrown = catchThrowable(() -> doCompletionsStreaming(params, client, clientAsync));
    assertThat(thrown).isInstanceOf(OpenAIIoException.class);

    getTesting()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                maybeWithTransportSpan(span ->
                    assertChatSpan(span)
                        .hasException(emitExceptionAsSpanEvents() ? thrown : null)
                        .hasAttributesSatisfyingExactly(
                            equalTo(ERROR_TYPE, OpenAIIoException.class.getName()),
                            equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                            equalTo(GEN_AI_OPERATION_NAME, CHAT),
                            equalTo(SERVER_ADDRESS, "localhost"),
                            equalTo(SERVER_PORT, 9999),
                            equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL),
                            equalTo(GEN_AI_REQUEST_STREAM, true)))));

    getTesting()
        .waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            metric ->
                metric
                    .hasName("gen_ai.client.operation.duration")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasSumGreaterThan(0.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(ERROR_TYPE, OpenAIIoException.class.getName()),
                                equalTo(GEN_AI_PROVIDER_NAME, OPENAI),
                                equalTo(GEN_AI_OPERATION_NAME, CHAT),
                                equalTo(SERVER_ADDRESS, "localhost"),
                                equalTo(SERVER_PORT, 9999),
                                equalTo(GEN_AI_REQUEST_MODEL, TEST_CHAT_MODEL))));

    SpanContext spanCtx = getTesting().waitForTraces(1).get(0).get(0).getSpanContext();

    getTesting().waitAndAssertLogRecords(connectionErrorLogs(spanCtx, thrown));
  }

  private List<Consumer<LogRecordDataAssert>> connectionErrorLogs(
      SpanContext spanCtx, Throwable thrown) {
    List<Consumer<LogRecordDataAssert>> assertions = new ArrayList<>();
    assertions.add(log ->
        log.hasAttributesSatisfyingExactly(
                equalTo(GEN_AI_PROVIDER_NAME, OPENAI), equalTo(EVENT_NAME, "gen_ai.user.message"))
            .hasSpanContext(spanCtx)
            .hasBody(Value.of(KeyValue.of("content", Value.of(TEST_CHAT_INPUT)))));
    assertions.addAll(genAiClientExceptionLogs(thrown));
    return assertions;
  }

  protected static ChatCompletionMessageParam createUserMessage(String content) {
    return ChatCompletionMessageParam.ofUser(
        ChatCompletionUserMessageParam.builder()
            .content(ChatCompletionUserMessageParam.Content.ofText(content))
            .build());
  }

  private static ChatCompletionMessageParam createDeveloperMessage(String content) {
    return ChatCompletionMessageParam.ofDeveloper(
        ChatCompletionDeveloperMessageParam.builder()
            .content(ChatCompletionDeveloperMessageParam.Content.ofText(content))
            .build());
  }

  protected static ChatCompletionMessageParam createSystemMessage(String content) {
    return ChatCompletionMessageParam.ofSystem(
        ChatCompletionSystemMessageParam.builder()
            .content(ChatCompletionSystemMessageParam.Content.ofText(content))
            .build());
  }

  protected static ChatCompletionMessageParam createAssistantMessage(
      List<ChatCompletionMessageToolCall> toolCalls) {
    return ChatCompletionMessageParam.ofAssistant(
        ChatCompletionAssistantMessageParam.builder().toolCalls(toolCalls).build());
  }

  protected static ChatCompletionTool buildGetWeatherToolDefinition() {
    Map<String, JsonValue> location = new HashMap<>();
    location.put("type", JsonValue.from("string"));
    location.put("description", JsonValue.from("The location to get the current temperature for"));

    Map<String, JsonValue> properties = new HashMap<>();
    properties.put("location", JsonObject.of(location));

    return testHelper.chatCompletionTool(
        FunctionDefinition.builder()
            .name("get_weather")
            .parameters(
                FunctionParameters.builder()
                    .putAdditionalProperty("type", JsonValue.from("object"))
                    .putAdditionalProperty("required", JsonValue.from(singletonList("location")))
                    .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                    .putAdditionalProperty("properties", JsonObject.of(properties))
                    .build())
            .build());
  }

  protected static ChatCompletionMessageParam createToolMessage(String response, String id) {
    return ChatCompletionMessageParam.ofTool(
        ChatCompletionToolMessageParam.builder()
            .toolCallId(id)
            .content(ChatCompletionToolMessageParam.Content.ofText(response))
            .build());
  }
}
