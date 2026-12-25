/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.AwsIncubatingAttributes.AWS_REQUEST_ID;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SERVICE;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SYSTEM;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.opentelemetry.testing.internal.armeria.common.HttpResponse;
import io.opentelemetry.testing.internal.armeria.common.HttpStatus;
import io.opentelemetry.testing.internal.armeria.common.MediaType;
import io.opentelemetry.testing.internal.armeria.testing.junit5.server.mock.MockWebServerExtension;
import javax.annotation.Nullable;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.BatchExecuteStatementRequest;
import software.amazon.awssdk.services.dynamodb.model.BatchStatementRequest;

class DynamoDbPartiqlTest {
  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @RegisterExtension static final MockWebServerExtension server = new MockWebServerExtension();

  @ParameterizedTest
  @CsvSource(
      value = {
        "{\"Code\":\"ConditionalCheckFailed\"}|ConditionalCheckFailed",
        "{\"Code\":\"FutureServiceCode\"}|FutureServiceCode",
        "{}|_OTHER",
        "{\"Code\":\"   \"}|_OTHER",
        "|"
      },
      delimiter = '|')
  @SuppressWarnings("deprecation") // using deprecated semconv
  void batchStatementOutcome(@Nullable String firstError, @Nullable String errorType) {
    String remaining =
        firstError == null
            ? "{},{}"
            : "{\"Error\":" + firstError + "},{\"Error\":{\"Code\":\"ValidationError\"}}";
    server.enqueue(
        HttpResponse.of(
            HttpStatus.OK, MediaType.JSON_UTF_8, "{\"Responses\":[{}," + remaining + "]}"));
    try (DynamoDbClient client =
        DynamoDbClient.builder()
            .endpointOverride(server.httpUri())
            .region(Region.US_WEST_2)
            .credentialsProvider(
                StaticCredentialsProvider.create(AwsBasicCredentials.create("access", "secret")))
            .overrideConfiguration(
                ClientOverrideConfiguration.builder()
                    .addExecutionInterceptor(
                        AwsSdkTelemetry.create(testing.getOpenTelemetry())
                            .createExecutionInterceptor())
                    .build())
            .build()) {
      BatchStatementRequest statement =
          BatchStatementRequest.builder().statement("SELECT * FROM items WHERE id = 'a'").build();
      assertThat(
              client
                  .batchExecuteStatement(
                      BatchExecuteStatementRequest.builder()
                          .statements(statement, statement, statement)
                          .build())
                  .responses())
          .hasSize(3);
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("DynamoDb.BatchExecuteStatement")
                .hasKind(SpanKind.CLIENT)
                .hasNoParent()
                .hasStatus(errorType == null ? StatusData.unset() : StatusData.error())
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, "aws.dynamodb"),
                    equalTo(DB_OPERATION_NAME, "BatchExecuteStatement"),
                    equalTo(DB_RESPONSE_STATUS_CODE, null),
                    equalTo(ERROR_TYPE, errorType),
                    equalTo(HTTP_REQUEST_METHOD, "POST"),
                    equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
                    equalTo(SERVER_ADDRESS, "127.0.0.1"),
                    equalTo(SERVER_PORT, server.httpPort()),
                    equalTo(URL_FULL, server.httpUri() + "/"),
                    equalTo(AWS_REQUEST_ID, "UNKNOWN"),
                    equalTo(RPC_SYSTEM, "aws-api"),
                    equalTo(RPC_SERVICE, "DynamoDb"),
                    equalTo(RPC_METHOD, "BatchExecuteStatement"))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.aws-sdk-2.2",
        "db.client.operation.duration",
        metrics ->
            metrics.satisfiesExactly(metric ->
                assertThat(metric)
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasCount(1)
                            .hasAttributesSatisfyingExactly(
                                equalTo(DB_SYSTEM_NAME, "aws.dynamodb"),
                                equalTo(DB_OPERATION_NAME, "BatchExecuteStatement"),
                                equalTo(DB_RESPONSE_STATUS_CODE, null),
                                equalTo(ERROR_TYPE, errorType)))));
  }
}
