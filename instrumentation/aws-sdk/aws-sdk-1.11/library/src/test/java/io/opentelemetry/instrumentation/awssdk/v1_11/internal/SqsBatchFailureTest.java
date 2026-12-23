/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v1_11.internal;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.AwsIncubatingAttributes.AWS_SQS_QUEUE_URL;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_BATCH_MESSAGE_COUNT;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_TYPE;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SERVICE;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SYSTEM;

import com.amazonaws.DefaultRequest;
import com.amazonaws.Response;
import com.amazonaws.auth.AWSStaticCredentialsProvider;
import com.amazonaws.auth.BasicAWSCredentials;
import com.amazonaws.client.builder.AwsClientBuilder.EndpointConfiguration;
import com.amazonaws.services.sqs.AmazonSQS;
import com.amazonaws.services.sqs.AmazonSQSClientBuilder;
import com.amazonaws.services.sqs.model.BatchResultErrorEntry;
import com.amazonaws.services.sqs.model.DeleteMessageBatchRequest;
import com.amazonaws.services.sqs.model.DeleteMessageBatchRequestEntry;
import com.amazonaws.services.sqs.model.DeleteMessageBatchResult;
import com.amazonaws.services.sqs.model.SendMessageBatchRequest;
import com.amazonaws.services.sqs.model.SendMessageBatchRequestEntry;
import com.amazonaws.services.sqs.model.SendMessageBatchResult;
import io.opentelemetry.instrumentation.awssdk.v1_11.AwsSdkTelemetry;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.opentelemetry.testing.internal.armeria.common.HttpResponse;
import io.opentelemetry.testing.internal.armeria.common.HttpStatus;
import io.opentelemetry.testing.internal.armeria.common.MediaType;
import io.opentelemetry.testing.internal.armeria.testing.junit5.server.mock.MockWebServerExtension;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class SqsBatchFailureTest {
  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @RegisterExtension static final MockWebServerExtension server = new MockWebServerExtension();

  @Test
  void mixedSendBatch() {
    enqueueResponse(
        "{\"Successful\":[{\"Id\":\"first\",\"MessageId\":\"message-id\","
            + "\"MD5OfMessageBody\":\"78e731027d8fd50ed642340b7c9a63b3\"}],"
            + "\"Failed\":[{\"Id\":\"second\",\"Code\":\"InternalError\",\"SenderFault\":false}]}",
        "<SendMessageBatchResponse><SendMessageBatchResult>"
            + "<SendMessageBatchResultEntry><Id>first</Id><MessageId>message-id</MessageId>"
            + "<MD5OfMessageBody>78e731027d8fd50ed642340b7c9a63b3</MD5OfMessageBody>"
            + "</SendMessageBatchResultEntry>"
            + "<BatchResultErrorEntry><Id>second</Id><Code>InternalError</Code>"
            + "<SenderFault>false</SenderFault></BatchResultErrorEntry>"
            + "</SendMessageBatchResult></SendMessageBatchResponse>");
    AmazonSQS client = createClient();
    try {
      SendMessageBatchResult result =
          client.sendMessageBatch(
              new SendMessageBatchRequest(queueUrl())
                  .withEntries(
                      new SendMessageBatchRequestEntry("first", "message"),
                      new SendMessageBatchRequestEntry("second", "message")));
      assertThat(result.getSuccessful()).hasSize(1);
      assertThat(result.getFailed())
          .extracting(BatchResultErrorEntry::getCode)
          .containsExactly("InternalError");
    } finally {
      client.shutdown();
    }

    assertBatchError("SendMessageBatch", "send", "send", 2, "InternalError");
    testing.waitAndAssertMetrics(
        "io.opentelemetry.aws-sdk-1.11",
        "messaging.client.sent.messages",
        metrics ->
            metrics.satisfiesExactly(metric ->
                assertThat(metric)
                    .hasLongSumPointsSatisfying(point ->
                        point
                            .hasValue(2)
                            .hasAttributesSatisfying(equalTo(ERROR_TYPE, "InternalError")))));
  }

  @Test
  void failedDeleteBatch() {
    enqueueResponse(
        "{\"Failed\":[{\"Id\":\"first\",\"Code\":\"ReceiptHandleIsInvalid\",\"SenderFault\":true}]}",
        "<DeleteMessageBatchResponse><DeleteMessageBatchResult>"
            + "<BatchResultErrorEntry><Id>first</Id><Code>ReceiptHandleIsInvalid</Code>"
            + "<SenderFault>true</SenderFault></BatchResultErrorEntry>"
            + "</DeleteMessageBatchResult></DeleteMessageBatchResponse>");
    AmazonSQS client = createClient();
    try {
      DeleteMessageBatchResult result =
          client.deleteMessageBatch(
              new DeleteMessageBatchRequest(queueUrl())
                  .withEntries(new DeleteMessageBatchRequestEntry("first", "handle")));
      assertThat(result.getSuccessful()).isEmpty();
      assertThat(result.getFailed())
          .extracting(BatchResultErrorEntry::getCode)
          .containsExactly("ReceiptHandleIsInvalid");
    } finally {
      client.shutdown();
    }

    assertBatchError("DeleteMessageBatch", "delete", "settle", 1, "ReceiptHandleIsInvalid");
  }

  @Test
  void usesFirstNonBlankFailureCode() {
    SendMessageBatchResult response =
        new SendMessageBatchResult()
            .withFailed(
                new BatchResultErrorEntry(),
                new BatchResultErrorEntry().withCode(" "),
                new BatchResultErrorEntry().withCode("InternalError"),
                new BatchResultErrorEntry().withCode("ThrottlingException"));
    assertThat(SqsImpl.getBatchErrorType(response)).isEqualTo("InternalError");
  }

  @Test
  void fallsBackWhenFailureCodesAreBlankOrMissing() {
    DeleteMessageBatchResult response =
        new DeleteMessageBatchResult()
            .withFailed(new BatchResultErrorEntry().withCode(" "), new BatchResultErrorEntry());
    assertThat(SqsImpl.getBatchErrorType(response)).isEqualTo("_OTHER");
  }

  @SuppressWarnings("deprecation")
  private static void assertBatchError(
      String rpcMethod, String operation, String operationType, int batchSize, String errorType) {
    URI endpoint = server.httpUri();
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(operation + " batch")
                .hasStatus(StatusData.error())
                .hasAttributesSatisfyingExactly(
                    equalTo(AWS_SQS_QUEUE_URL, queueUrl()),
                    equalTo(RPC_SYSTEM, "aws-api"),
                    equalTo(RPC_SERVICE, "AmazonSQS"),
                    equalTo(RPC_METHOD, rpcMethod),
                    equalTo(HTTP_REQUEST_METHOD, "POST"),
                    equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
                    equalTo(URL_FULL, endpoint.getScheme() + "://" + endpoint.getAuthority()),
                    equalTo(SERVER_ADDRESS, endpoint.getHost()),
                    equalTo(SERVER_PORT, endpoint.getPort()),
                    equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                    equalTo(stringKey("messaging.system.name"), "aws.sqs"),
                    equalTo(MESSAGING_DESTINATION_NAME, "batch"),
                    equalTo(MESSAGING_OPERATION_NAME, operation),
                    equalTo(MESSAGING_OPERATION_TYPE, operationType),
                    equalTo(MESSAGING_BATCH_MESSAGE_COUNT, batchSize),
                    equalTo(ERROR_TYPE, errorType))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.aws-sdk-1.11",
        "messaging.client.operation.duration",
        metrics ->
            metrics.satisfiesExactly(metric ->
                assertThat(metric)
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasCount(1)
                            .hasAttributesSatisfying(equalTo(ERROR_TYPE, errorType)))));
  }

  @Test
  void terminalExceptionTakesPrecedenceOverFailedEntry() {
    SendMessageBatchRequest request = new SendMessageBatchRequest();
    Response<SendMessageBatchResult> response =
        new Response<>(
            new SendMessageBatchResult()
                .withFailed(new BatchResultErrorEntry().withCode("InternalError")),
            null);
    assertThat(
            new SqsAttributesGetter()
                .getErrorType(
                    new DefaultRequest<>(request, "AmazonSQS"),
                    response,
                    new IllegalStateException()))
        .isEqualTo(IllegalStateException.class.getName());
  }

  private static AmazonSQS createClient() {
    return AmazonSQSClientBuilder.standard()
        .withEndpointConfiguration(
            new EndpointConfiguration(server.httpUri().toString(), "us-west-2"))
        .withCredentials(new AWSStaticCredentialsProvider(new BasicAWSCredentials("x", "x")))
        .withRequestHandlers(
            AwsSdkTelemetry.builder(testing.getOpenTelemetry())
                .setBatchSendMessageCreationSpansEnabled(false)
                .build()
                .createRequestHandler())
        .build();
  }

  private static String queueUrl() {
    return server.httpUri().resolve("/000000000000/batch").toString();
  }

  private static void enqueueResponse(String json, String xml) {
    server.enqueue(
        testLatestDeps()
            ? HttpResponse.of(HttpStatus.OK, MediaType.JSON_UTF_8, json)
            : HttpResponse.of(HttpStatus.OK, MediaType.XML_UTF_8, xml));
  }
}
