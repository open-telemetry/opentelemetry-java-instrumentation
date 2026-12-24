/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opensearch.v3_0;

import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.opensearch.client.opensearch._types.ErrorResponse;
import org.opensearch.client.opensearch._types.OpenSearchException;
import org.opensearch.client.opensearch.core.BulkResponse;
import org.opensearch.client.opensearch.core.bulk.OperationType;

class OpenSearchAttributesGetterTest {

  @RegisterExtension
  static final LibraryInstrumentationExtension testing = LibraryInstrumentationExtension.create();

  private final OpenSearchAttributesGetter getter = new OpenSearchAttributesGetter();
  private final OpenSearchRequest request = OpenSearchRequest.create("GET", null, null);

  @ParameterizedTest
  @ValueSource(ints = {99, 100, 200, 399, 400})
  void recordsAvailableResponseStatuses(int statusCode) {
    OpenSearchException error =
        new OpenSearchException(
            ErrorResponse.of(response ->
                response.status(statusCode).error(cause -> cause.type("test").reason("test"))));

    assertStatus(error, statusCode);
    assertStatus(new CompletionException(error), statusCode);
  }

  private void assertStatus(Throwable error, int statusCode) {
    assertThat(getter.getDbResponseStatusCode(request, null, error))
        .isEqualTo(Integer.toString(statusCode));
    String expectedErrorType;
    if (statusCode >= 400 || statusCode < 100) {
      expectedErrorType = Integer.toString(statusCode);
    } else if (error instanceof CompletionException) {
      expectedErrorType = CompletionException.class.getName();
    } else {
      expectedErrorType = OpenSearchException.class.getName();
    }
    assertThat(getter.getErrorType(request, null, error)).isEqualTo(expectedErrorType);
  }

  @Test
  void marksBulkFailureWithoutAnItemErrorStatus() {
    OpenSearchRequest bulkRequest = OpenSearchRequest.create("POST", null, null);
    BulkResponse response =
        BulkResponse.of(bulk ->
            bulk.errors(true)
                .took(1)
                .items(item ->
                    item.operationType(OperationType.Create)
                        .index("test")
                        .status(200)
                        .error(cause -> cause.type("test").reason("test"))));
    Instrumenter<OpenSearchRequest, Object> instrumenter = OpenSearchSingletons.instrumenter();
    Context context = instrumenter.start(Context.root(), bulkRequest);
    instrumenter.end(context, bulkRequest, response, null);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasStatus(StatusData.error()).hasAttribute(ERROR_TYPE, "_OTHER")));
  }

  @Test
  void omitsResponseStatusWithoutServerCode() {
    assertThat(getter.getDbResponseStatusCode(request, null, null)).isNull();
    assertThat(getter.getDbResponseStatusCode(request, null, new IllegalStateException("test")))
        .isNull();
    assertThat(getter.getErrorType(request, null, new IllegalStateException("test")))
        .isEqualTo(IllegalStateException.class.getName());
  }
}
