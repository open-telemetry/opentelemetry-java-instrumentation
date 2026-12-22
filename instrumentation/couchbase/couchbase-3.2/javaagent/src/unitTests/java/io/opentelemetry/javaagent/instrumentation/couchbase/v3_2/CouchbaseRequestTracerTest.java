/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.couchbase.v3_2;

import static com.couchbase.client.core.cnc.TracingIdentifiers.TRANSACTION_OP_GET;
import static io.opentelemetry.api.trace.SpanKind.CLIENT;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.Collections.emptyList;

import com.couchbase.client.core.cnc.RequestTracer;
import com.couchbase.client.core.transaction.support.SpanWrapper;
import io.opentelemetry.sdk.testing.junit5.OpenTelemetryExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class CouchbaseRequestTracerTest {

  @RegisterExtension static final OpenTelemetryExtension testing = OpenTelemetryExtension.create();

  @Test
  void classifiesStatusOnlyTransactionFailure() {
    RequestTracer tracer = CouchbaseRequestTracer.create(testing.getOpenTelemetry());
    SpanWrapper span = SpanWrapper.create(tracer, TRANSACTION_OP_GET, null);
    // The SDK marks pre-dispatch transaction expiry as ERROR without recording an exception.
    span.setErrorStatus();
    span.finish();

    assertThat(testing.getSpans())
        .singleElement()
        .satisfies(data ->
            assertThat(data)
                .hasKind(CLIENT)
                .hasStatus(StatusData.error())
                .hasAttributesSatisfyingExactly(equalTo(ERROR_TYPE, "_OTHER"))
                .hasEvents(emptyList()));
  }

  @Test
  void leavesSuccessfulTransactionUnclassified() {
    RequestTracer tracer = CouchbaseRequestTracer.create(testing.getOpenTelemetry());
    SpanWrapper span = SpanWrapper.create(tracer, TRANSACTION_OP_GET, null);
    span.finish();

    assertThat(testing.getSpans())
        .singleElement()
        .satisfies(
            data -> assertThat(data).hasStatus(StatusData.unset()).hasTotalAttributeCount(0));
  }
}
