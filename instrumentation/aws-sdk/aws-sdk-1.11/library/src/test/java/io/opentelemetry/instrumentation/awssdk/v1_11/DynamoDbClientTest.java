/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v1_11;

import static io.opentelemetry.instrumentation.testing.junit.db.DbClientMetricsTestUtil.assertDurationMetric;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_COLLECTION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.AwsIncubatingAttributes.AWS_DYNAMODB_TABLE_NAMES;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SERVICE;
import static io.opentelemetry.semconv.incubating.RpcIncubatingAttributes.RPC_SYSTEM;
import static java.util.Collections.singletonList;

import com.amazonaws.DefaultRequest;
import com.amazonaws.Response;
import com.amazonaws.handlers.RequestHandler2;
import com.amazonaws.http.HttpMethodName;
import com.amazonaws.http.HttpResponse;
import com.amazonaws.services.dynamodbv2.AmazonDynamoDBClientBuilder;
import com.amazonaws.services.dynamodbv2.model.CreateTableRequest;
import com.amazonaws.services.dynamodbv2.model.CreateTableResult;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.net.URI;
import java.net.URISyntaxException;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DynamoDbClientTest extends AbstractDynamoDbClientTest {
  @RegisterExtension
  private static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @ParameterizedTest
  @ValueSource(ints = {-1, 443, 8443})
  @SuppressWarnings("deprecation") // using deprecated semconv
  void httpsEndpointPort(int port) throws URISyntaxException {
    URI endpoint = new URI("https", null, "dynamodb.example", port, null, null, null);
    DefaultRequest<CreateTableRequest> request =
        new DefaultRequest<>(new CreateTableRequest("items", null), "AmazonDynamoDBv2");
    request.setEndpoint(endpoint);
    request.setHttpMethod(HttpMethodName.POST);
    HttpResponse response = new HttpResponse(request, null);
    response.setStatusCode(200);
    RequestHandler2 handler =
        AwsSdkTelemetry.create(testing.getOpenTelemetry()).createRequestHandler();

    handler.beforeRequest(request);
    handler.afterResponse(request, new Response<>(new CreateTableResult(), response));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("DynamoDBv2.CreateTable")
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, "aws.dynamodb"),
                    equalTo(DB_OPERATION_NAME, "CreateTable"),
                    equalTo(DB_COLLECTION_NAME, "items"),
                    equalTo(AWS_DYNAMODB_TABLE_NAMES, singletonList("items")),
                    equalTo(RPC_SYSTEM, "aws-api"),
                    equalTo(RPC_SERVICE, "AmazonDynamoDBv2"),
                    equalTo(RPC_METHOD, "CreateTable"),
                    equalTo(HTTP_REQUEST_METHOD, "POST"),
                    equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
                    equalTo(URL_FULL, endpoint.toString()),
                    equalTo(SERVER_ADDRESS, endpoint.getHost()),
                    equalTo(SERVER_PORT, port == 8443 ? 8443L : null))));
    if (port == 8443) {
      assertDurationMetric(
          testing,
          "io.opentelemetry.aws-sdk-1.11",
          DB_SYSTEM_NAME,
          DB_OPERATION_NAME,
          DB_COLLECTION_NAME,
          SERVER_ADDRESS,
          SERVER_PORT);
    } else {
      assertDurationMetric(
          testing,
          "io.opentelemetry.aws-sdk-1.11",
          DB_SYSTEM_NAME,
          DB_OPERATION_NAME,
          DB_COLLECTION_NAME,
          SERVER_ADDRESS);
    }
  }

  @Override
  public AmazonDynamoDBClientBuilder configureClient(AmazonDynamoDBClientBuilder clientBuilder) {
    return clientBuilder.withRequestHandlers(
        AwsSdkTelemetry.builder(testing().getOpenTelemetry())
            .setCaptureExperimentalSpanAttributes(captureExperimentalSpanAttributes())
            .build()
            .createRequestHandler());
  }
}
