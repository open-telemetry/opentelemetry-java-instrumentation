/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v1_11;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SERVICE;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SYSTEM;

import com.amazonaws.auth.AWSStaticCredentialsProvider;
import com.amazonaws.auth.BasicAWSCredentials;
import com.amazonaws.client.builder.AwsClientBuilder.EndpointConfiguration;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDB;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDBClientBuilder;
import com.amazonaws.services.dynamodbv2.model.BatchExecuteStatementRequest;
import com.amazonaws.services.dynamodbv2.model.BatchStatementRequest;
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
    AmazonDynamoDB client =
        AmazonDynamoDBClientBuilder.standard()
            .withEndpointConfiguration(
                new EndpointConfiguration(server.httpUri().toString(), "us-west-2"))
            .withCredentials(
                new AWSStaticCredentialsProvider(new BasicAWSCredentials("access", "secret")))
            .withRequestHandlers(
                AwsSdkTelemetry.create(testing.getOpenTelemetry()).createRequestHandler())
            .build();
    try {
      BatchStatementRequest statement =
          new BatchStatementRequest().withStatement("SELECT * FROM items WHERE id = 'a'");
      assertThat(
              client
                  .batchExecuteStatement(
                      new BatchExecuteStatementRequest()
                          .withStatements(statement, statement, statement))
                  .getResponses())
          .hasSize(3);
    } finally {
      client.shutdown();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("DynamoDBv2.BatchExecuteStatement")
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
                    equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                    equalTo(SERVER_ADDRESS, "127.0.0.1"),
                    equalTo(SERVER_PORT, server.httpPort()),
                    equalTo(URL_FULL, server.httpUri().toString()),
                    equalTo(RPC_SYSTEM, "aws-api"),
                    equalTo(RPC_SERVICE, "AmazonDynamoDBv2"),
                    equalTo(RPC_METHOD, "BatchExecuteStatement"))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.aws-sdk-1.11",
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
                                equalTo(ERROR_TYPE, errorType),
                                equalTo(SERVER_ADDRESS, "127.0.0.1"),
                                equalTo(SERVER_PORT, server.httpPort())))));
  }
}
