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
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;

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
      value = {"ConditionalCheckFailed|ConditionalCheckFailed", "FutureServiceCode|_OTHER", "|"},
      delimiter = '|')
  void batchStatementOutcome(@Nullable String code, @Nullable String errorType) {
    String remaining =
        code == null
            ? "{},{}"
            : "{\"Error\":{\"Code\":\"" + code + "\"}},{\"Error\":{\"Code\":\"ValidationError\"}}";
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
                .hasStatus(errorType == null ? StatusData.unset() : StatusData.error())
                .hasAttributesSatisfying(
                    equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
                    equalTo(DB_OPERATION_NAME, "BatchExecuteStatement"),
                    equalTo(DB_RESPONSE_STATUS_CODE, null),
                    equalTo(ERROR_TYPE, errorType))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.aws-sdk-2.2",
        "db.client.operation.duration",
        metrics ->
            metrics.satisfiesExactly(metric ->
                assertThat(metric)
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasCount(1)
                            .hasAttributesSatisfying(
                                equalTo(DB_SYSTEM_NAME, "aws.dynamodb"),
                                equalTo(DB_OPERATION_NAME, "BatchExecuteStatement"),
                                equalTo(DB_RESPONSE_STATUS_CODE, null),
                                equalTo(ERROR_TYPE, errorType)))));
  }
}
