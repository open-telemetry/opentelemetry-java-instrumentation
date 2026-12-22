/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v1_11.internal;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;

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
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SqsBatchFailureTest {
  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @RegisterExtension static final MockWebServerExtension server = new MockWebServerExtension();

  @ParameterizedTest
  @CsvSource({
    "true, 0,",
    "true, 1, InternalError",
    "true, 2, InternalError",
    "true, 2, _OTHER",
    "false, 0,",
    "false, 1, ReceiptHandleIsInvalid",
    "false, 2, ReceiptHandleIsInvalid",
    "false, 2, _OTHER",
  })
  void batchResponse(boolean send, int failureCount, @Nullable String errorType) {
    server.enqueue(batchResponseBody(send, failureCount, errorType));
    String queueUrl = server.httpUri().resolve("/000000000000/batch").toString();
    AmazonSQS client =
        AmazonSQSClientBuilder.standard()
            .withEndpointConfiguration(
                new EndpointConfiguration(server.httpUri().toString(), "us-west-2"))
            .withCredentials(new AWSStaticCredentialsProvider(new BasicAWSCredentials("x", "x")))
            .withRequestHandlers(
                AwsSdkTelemetry.builder(testing.getOpenTelemetry())
                    .setBatchSendMessageCreationSpansEnabled(false)
                    .build()
                    .createRequestHandler())
            .build();
    try {
      if (send) {
        SendMessageBatchResult result =
            client.sendMessageBatch(
                new SendMessageBatchRequest(queueUrl)
                    .withEntries(
                        new SendMessageBatchRequestEntry("first", "message"),
                        new SendMessageBatchRequestEntry("second", "message")));
        assertThat(result.getSuccessful()).hasSize(2 - failureCount);
        assertThat(result.getFailed()).hasSize(failureCount);
      } else {
        DeleteMessageBatchResult result =
            client.deleteMessageBatch(
                new DeleteMessageBatchRequest(queueUrl)
                    .withEntries(
                        new DeleteMessageBatchRequestEntry("first", "handle1"),
                        new DeleteMessageBatchRequestEntry("second", "handle2")));
        assertThat(result.getSuccessful()).hasSize(2 - failureCount);
        assertThat(result.getFailed()).hasSize(failureCount);
      }
    } finally {
      client.shutdown();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(send ? "send batch" : "delete batch")
                .hasStatus(errorType == null ? StatusData.unset() : StatusData.error())
                .hasAttributesSatisfying(
                    equalTo(HTTP_RESPONSE_STATUS_CODE, 200), equalTo(ERROR_TYPE, errorType))));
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
    if (send) {
      testing.waitAndAssertMetrics(
          "io.opentelemetry.aws-sdk-1.11",
          "messaging.client.sent.messages",
          metrics ->
              metrics.satisfiesExactly(metric ->
                  assertThat(metric)
                      .hasLongSumPointsSatisfying(point ->
                          point
                              .hasValue(2)
                              .hasAttributesSatisfying(equalTo(ERROR_TYPE, errorType)))));
    }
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

  private static HttpResponse batchResponseBody(
      boolean send, int failureCount, @Nullable String errorType) {
    String code = "_OTHER".equals(errorType) ? null : errorType;
    String operation = send ? "SendMessageBatch" : "DeleteMessageBatch";
    String md5 = "78e731027d8fd50ed642340b7c9a63b3";
    if (testLatestDeps()) {
      String sendFields =
          send ? ",\"MessageId\":\"message-id\",\"MD5OfMessageBody\":\"" + md5 + "\"" : "";
      String firstSuccess = "{\"Id\":\"first\"" + sendFields + "}";
      String secondSuccess = "{\"Id\":\"second\"" + sendFields + "}";
      String firstFailure = "{\"Id\":\"first\",\"Code\":\" \",\"SenderFault\":false}";
      String secondFailure =
          "{\"Id\":\"second\",\"SenderFault\":false,\"Message\":\"Entry second failed\""
              + (code == null ? "" : ",\"Code\":\"" + code + "\"")
              + "}";
      String successful =
          failureCount == 2 ? "" : firstSuccess + (failureCount == 0 ? "," + secondSuccess : "");
      String failed =
          failureCount == 0 ? "" : (failureCount == 2 ? firstFailure + "," : "") + secondFailure;
      return HttpResponse.of(
          HttpStatus.OK,
          MediaType.JSON_UTF_8,
          "{\"Successful\":[" + successful + "],\"Failed\":[" + failed + "]}");
    }
    String sendFields =
        send
            ? "<MessageId>message-id</MessageId><MD5OfMessageBody>" + md5 + "</MD5OfMessageBody>"
            : "";
    String successful = "";
    if (failureCount < 2) {
      successful =
          "<"
              + operation
              + "ResultEntry><Id>first</Id>"
              + sendFields
              + "</"
              + operation
              + "ResultEntry>";
    }
    if (failureCount == 0) {
      successful +=
          "<"
              + operation
              + "ResultEntry><Id>second</Id>"
              + sendFields
              + "</"
              + operation
              + "ResultEntry>";
    }
    String failed =
        failureCount == 2
            ? "<BatchResultErrorEntry><Id>first</Id><Code> </Code><SenderFault>false</SenderFault></BatchResultErrorEntry>"
            : "";
    if (failureCount > 0) {
      failed +=
          "<BatchResultErrorEntry><Id>second</Id><SenderFault>false</SenderFault>"
              + "<Message>Entry second failed</Message>"
              + (code == null ? "" : "<Code>" + code + "</Code>")
              + "</BatchResultErrorEntry>";
    }
    return HttpResponse.of(
        HttpStatus.OK,
        MediaType.XML_UTF_8,
        "<"
            + operation
            + "Response><"
            + operation
            + "Result>"
            + successful
            + failed
            + "</"
            + operation
            + "Result></"
            + operation
            + "Response>");
  }
}
