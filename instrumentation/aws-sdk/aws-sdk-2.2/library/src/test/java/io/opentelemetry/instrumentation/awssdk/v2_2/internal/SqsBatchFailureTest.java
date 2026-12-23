/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.AwsIncubatingAttributes.AWS_REQUEST_ID;
import static io.opentelemetry.semconv.incubating.AwsIncubatingAttributes.AWS_SQS_QUEUE_URL;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_BATCH_MESSAGE_COUNT;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_DESTINATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_NAME;
import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_OPERATION_TYPE;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SERVICE;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SYSTEM;

import io.opentelemetry.instrumentation.awssdk.v2_2.AwsSdkTelemetry;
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
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.BatchResultErrorEntry;
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchRequestEntry;
import software.amazon.awssdk.services.sqs.model.DeleteMessageBatchResponse;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequestEntry;
import software.amazon.awssdk.services.sqs.model.SendMessageBatchResponse;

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
    try (SqsClient client = createClient()) {
      SendMessageBatchResponse result =
          client.sendMessageBatch(request ->
              request
                  .queueUrl(queueUrl())
                  .entries(
                      SendMessageBatchRequestEntry.builder()
                          .id("first")
                          .messageBody("message")
                          .build(),
                      SendMessageBatchRequestEntry.builder()
                          .id("second")
                          .messageBody("message")
                          .build()));
      assertThat(result.successful()).hasSize(1);
      assertThat(result.failed())
          .extracting(BatchResultErrorEntry::code)
          .containsExactly("InternalError");
    }

    assertBatchError("SendMessageBatch", "send", "send", 2, "InternalError");
    testing.waitAndAssertMetrics(
        "io.opentelemetry.aws-sdk-2.2",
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
    try (SqsClient client = createClient()) {
      DeleteMessageBatchResponse result =
          client.deleteMessageBatch(request ->
              request
                  .queueUrl(queueUrl())
                  .entries(
                      DeleteMessageBatchRequestEntry.builder()
                          .id("first")
                          .receiptHandle("handle")
                          .build()));
      assertThat(result.successful()).isEmpty();
      assertThat(result.failed())
          .extracting(BatchResultErrorEntry::code)
          .containsExactly("ReceiptHandleIsInvalid");
    }

    assertBatchError("DeleteMessageBatch", "delete", "settle", 1, "ReceiptHandleIsInvalid");
  }

  @Test
  void usesFirstNonBlankFailureCode() {
    SendMessageBatchResponse response =
        SendMessageBatchResponse.builder()
            .failed(
                BatchResultErrorEntry.builder().build(),
                BatchResultErrorEntry.builder().code(" ").build(),
                BatchResultErrorEntry.builder().code("InternalError").build(),
                BatchResultErrorEntry.builder().code("ThrottlingException").build())
            .build();
    assertThat(SqsImpl.getBatchErrorType(response)).isEqualTo("InternalError");
  }

  @Test
  void fallsBackWhenFailureCodesAreBlankOrMissing() {
    DeleteMessageBatchResponse response =
        DeleteMessageBatchResponse.builder()
            .failed(
                BatchResultErrorEntry.builder().code(" ").build(),
                BatchResultErrorEntry.builder().build())
            .build();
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
                    equalTo(AWS_REQUEST_ID, "UNKNOWN"),
                    equalTo(RPC_SYSTEM, "aws-api"),
                    equalTo(RPC_SERVICE, "Sqs"),
                    equalTo(RPC_METHOD, rpcMethod),
                    equalTo(HTTP_REQUEST_METHOD, "POST"),
                    equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
                    equalTo(URL_FULL, testLatestDeps() ? endpoint + "/" : endpoint.toString()),
                    equalTo(SERVER_ADDRESS, endpoint.getHost()),
                    equalTo(SERVER_PORT, endpoint.getPort()),
                    equalTo(stringKey("messaging.system.name"), "aws.sqs"),
                    equalTo(MESSAGING_DESTINATION_NAME, "batch"),
                    equalTo(MESSAGING_OPERATION_NAME, operation),
                    equalTo(MESSAGING_OPERATION_TYPE, operationType),
                    equalTo(MESSAGING_BATCH_MESSAGE_COUNT, batchSize),
                    equalTo(ERROR_TYPE, errorType))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.aws-sdk-2.2",
        "messaging.client.operation.duration",
        metrics ->
            metrics.satisfiesExactly(metric ->
                assertThat(metric)
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasCount(1)
                            .hasAttributesSatisfying(equalTo(ERROR_TYPE, errorType)))));
  }

  private static SqsClient createClient() {
    return SqsClient.builder()
        .endpointOverride(server.httpUri())
        .region(Region.US_WEST_2)
        .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("x", "x")))
        .overrideConfiguration(
            ClientOverrideConfiguration.builder()
                .addExecutionInterceptor(
                    AwsSdkTelemetry.builder(testing.getOpenTelemetry())
                        .setBatchSendMessageCreationSpansEnabled(false)
                        .build()
                        .createExecutionInterceptor())
                .build())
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
