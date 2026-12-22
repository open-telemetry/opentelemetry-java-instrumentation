/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;

import io.opentelemetry.instrumentation.awssdk.v2_2.AwsSdkTelemetry;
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
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.http.SdkHttpResponse;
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
    try (SqsClient client =
        SqsClient.builder()
            .endpointOverride(server.httpUri())
            .region(Region.US_WEST_2)
            .credentialsProvider(
                StaticCredentialsProvider.create(AwsBasicCredentials.create("x", "x")))
            .overrideConfiguration(
                ClientOverrideConfiguration.builder()
                    .addExecutionInterceptor(
                        AwsSdkTelemetry.builder(testing.getOpenTelemetry())
                            .setBatchSendMessageCreationSpansEnabled(false)
                            .build()
                            .createExecutionInterceptor())
                    .build())
            .build()) {
      if (send) {
        SendMessageBatchResponse result =
            client.sendMessageBatch(request ->
                request
                    .queueUrl(queueUrl)
                    .entries(
                        SendMessageBatchRequestEntry.builder()
                            .id("first")
                            .messageBody("message")
                            .build(),
                        SendMessageBatchRequestEntry.builder()
                            .id("second")
                            .messageBody("message")
                            .build()));
        assertThat(result.successful()).hasSize(2 - failureCount);
        assertThat(result.failed()).hasSize(failureCount);
      } else {
        DeleteMessageBatchResponse result =
            client.deleteMessageBatch(request ->
                request
                    .queueUrl(queueUrl)
                    .entries(
                        DeleteMessageBatchRequestEntry.builder()
                            .id("first")
                            .receiptHandle("handle1")
                            .build(),
                        DeleteMessageBatchRequestEntry.builder()
                            .id("second")
                            .receiptHandle("handle2")
                            .build()));
        assertThat(result.successful()).hasSize(2 - failureCount);
        assertThat(result.failed()).hasSize(failureCount);
      }
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(send ? "send batch" : "delete batch")
                .hasStatus(errorType == null ? StatusData.unset() : StatusData.error())
                .hasAttributesSatisfying(
                    equalTo(HTTP_RESPONSE_STATUS_CODE, 200), equalTo(ERROR_TYPE, errorType))));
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
    if (send) {
      testing.waitAndAssertMetrics(
          "io.opentelemetry.aws-sdk-2.2",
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
    Response response =
        new Response(
            SdkHttpResponse.builder().statusCode(200).build(),
            SendMessageBatchResponse.builder()
                .failed(BatchResultErrorEntry.builder().code("InternalError").build())
                .build());
    assertThat(
            new SqsAttributesGetter()
                .getErrorType(new ExecutionAttributes(), response, new IllegalStateException()))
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
