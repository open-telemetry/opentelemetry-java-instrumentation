/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.awssdk.v2_2.internal;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.api.common.AttributeKey.valueKey;
import static io.opentelemetry.api.trace.SpanKind.CLIENT;
import static io.opentelemetry.api.trace.SpanKind.INTERNAL;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.AwsIncubatingAttributes.AWS_REQUEST_ID;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SERVICE;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SYSTEM;
import static java.util.Collections.singletonList;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.net.URI;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.SdkHttpFullResponse;
import software.amazon.awssdk.http.async.AsyncExecuteRequest;
import software.amazon.awssdk.http.async.SdkAsyncHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.bedrockagentruntime.BedrockAgentRuntimeAsyncClient;
import software.amazon.awssdk.services.bedrockagentruntime.model.InvokeAgentRequest;
import software.amazon.awssdk.services.bedrockagentruntime.model.InvokeAgentResponseHandler;

class Aws2BedrockAgentRuntimeTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.aws-sdk-2.2";
  private static final String AGENT_ID = "AGENT12345";
  private static final String AGENT_ALIAS_ID = "ALIAS67890";
  private static final String SESSION_ID = "session-abc";
  private static final String INPUT_TEXT = "What is the weather in Paris?";
  private static final URI ENDPOINT = URI.create("http://localhost:12345");
  private static final boolean CAPTURE_MESSAGE_CONTENT =
      Boolean.getBoolean("otel.instrumentation.genai.capture-message-content");

  private static final AttributeKey<String> GEN_AI_OPERATION_NAME =
      stringKey("gen_ai.operation.name");
  private static final AttributeKey<String> GEN_AI_PROVIDER_NAME =
      stringKey("gen_ai.provider.name");
  private static final AttributeKey<String> GEN_AI_AGENT_ID = stringKey("gen_ai.agent.id");
  private static final AttributeKey<String> GEN_AI_AGENT_VERSION =
      stringKey("gen_ai.agent.version");
  private static final AttributeKey<String> GEN_AI_CONVERSATION_ID =
      stringKey("gen_ai.conversation.id");
  private static final AttributeKey<Value<?>> GEN_AI_INPUT_MESSAGES =
      valueKey("gen_ai.input.messages");

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  @SuppressWarnings("deprecation") // asserting legacy RPC attributes emitted by aws-sdk-2.2
  void invokeAgentRecordsSpanAndMetric() {
    BedrockAgentRuntimeAsyncClient client =
        BedrockAgentRuntimeAsyncClient.builder()
            .region(Region.US_EAST_1)
            .endpointOverride(ENDPOINT)
            .credentialsProvider(
                StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
            .httpClient(new StubAsyncHttpClient())
            .build();

    InvokeAgentRequest request =
        InvokeAgentRequest.builder()
            .agentId(AGENT_ID)
            .agentAliasId(AGENT_ALIAS_ID)
            .sessionId(SESSION_ID)
            .inputText(INPUT_TEXT)
            .build();

    testing.runWithSpan(
        "parent",
        () ->
            client
                .invokeAgent(
                    request,
                    InvokeAgentResponseHandler.builder()
                        .subscriber(InvokeAgentResponseHandler.Visitor.builder().build())
                        .build())
                .join());

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
            span -> {
              span.hasName("invoke_agent")
                  .hasKind(CLIENT)
                  .hasParent(trace.getSpan(0))
                  .hasStatus(StatusData.unset());
              if (CAPTURE_MESSAGE_CONTENT) {
                span.hasAttributesSatisfyingExactly(
                    equalTo(RPC_SYSTEM, "aws-api"),
                    equalTo(RPC_SERVICE, "BedrockAgentRuntime"),
                    equalTo(RPC_METHOD, "InvokeAgent"),
                    equalTo(HTTP_REQUEST_METHOD, "POST"),
                    equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
                    satisfies(URL_FULL, val -> val.startsWith(ENDPOINT.toString())),
                    equalTo(SERVER_ADDRESS, "localhost"),
                    equalTo(SERVER_PORT, 12345),
                    equalTo(AWS_REQUEST_ID, "req-123"),
                    equalTo(GEN_AI_OPERATION_NAME, "invoke_agent"),
                    equalTo(GEN_AI_PROVIDER_NAME, "aws.bedrock"),
                    equalTo(GEN_AI_AGENT_ID, AGENT_ID),
                    equalTo(GEN_AI_AGENT_VERSION, AGENT_ALIAS_ID),
                    equalTo(GEN_AI_CONVERSATION_ID, SESSION_ID),
                    equalTo(
                        GEN_AI_INPUT_MESSAGES,
                        Value.of(
                            singletonList(
                                Value.of(
                                    KeyValue.of("role", Value.of("user")),
                                    KeyValue.of(
                                        "parts",
                                        Value.of(
                                            singletonList(
                                                Value.of(
                                                    KeyValue.of("type", Value.of("text")),
                                                    KeyValue.of(
                                                        "content", Value.of(INPUT_TEXT)))))))))));
              } else {
                span.hasAttributesSatisfyingExactly(
                    equalTo(RPC_SYSTEM, "aws-api"),
                    equalTo(RPC_SERVICE, "BedrockAgentRuntime"),
                    equalTo(RPC_METHOD, "InvokeAgent"),
                    equalTo(HTTP_REQUEST_METHOD, "POST"),
                    equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
                    satisfies(URL_FULL, val -> val.startsWith(ENDPOINT.toString())),
                    equalTo(SERVER_ADDRESS, "localhost"),
                    equalTo(SERVER_PORT, 12345),
                    equalTo(AWS_REQUEST_ID, "req-123"),
                    equalTo(GEN_AI_OPERATION_NAME, "invoke_agent"),
                    equalTo(GEN_AI_PROVIDER_NAME, "aws.bedrock"),
                    equalTo(GEN_AI_AGENT_ID, AGENT_ID),
                    equalTo(GEN_AI_AGENT_VERSION, AGENT_ALIAS_ID),
                    equalTo(GEN_AI_CONVERSATION_ID, SESSION_ID));
              }
            }));

    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        "gen_ai.client.invoke_agent.duration",
        metrics ->
            metrics.anySatisfy(metric ->
                assertThat(metric)
                    .hasDescription("GenAI client invoke agent operation duration.")
                    .hasUnit("s")
                    .hasHistogramSatisfying(histogram ->
                        histogram.hasPointsSatisfying(point ->
                            point
                                .hasCount(1)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(GEN_AI_OPERATION_NAME, "invoke_agent"),
                                    equalTo(GEN_AI_PROVIDER_NAME, "aws.bedrock"))))));
  }

  static class StubAsyncHttpClient implements SdkAsyncHttpClient {
    @Override
    public CompletableFuture<Void> execute(AsyncExecuteRequest request) {
      SdkHttpFullResponse response =
          SdkHttpFullResponse.builder()
              .statusCode(200)
              .putHeader("x-amzn-requestid", "req-123")
              .putHeader("content-type", "application/vnd.amazon.eventstream")
              .build();
      request.responseHandler().onHeaders(response);
      request
          .responseHandler()
          .onStream((Subscriber<? super ByteBuffer> subscriber) ->
              subscriber.onSubscribe(
                  new Subscription() {
                    private boolean completed;

                    @Override
                    public void request(long n) {
                      if (!completed) {
                        completed = true;
                        subscriber.onComplete();
                      }
                    }

                    @Override
                    public void cancel() {}
                  }));
      return CompletableFuture.completedFuture(null);
    }

    @Override
    public void close() {}
  }
}
