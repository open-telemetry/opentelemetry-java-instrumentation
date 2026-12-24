/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opensearch.v3_0;

import static io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.DbExceptionEventExtractors.setDbClientExceptionEventExtractor;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DbConfig;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.DbSchemaUrls;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.SpanKindExtractor;
import org.opensearch.client.opensearch.core.BulkResponse;

class OpenSearchSingletons {
  private static final Instrumenter<OpenSearchRequest, Object> instrumenter = createInstrumenter();

  public static final boolean SANITIZE_SEARCH_QUERY =
      DbConfig.isQuerySanitizationEnabled(GlobalOpenTelemetry.get(), "opensearch");

  public static Instrumenter<OpenSearchRequest, Object> instrumenter() {
    return instrumenter;
  }

  private static Instrumenter<OpenSearchRequest, Object> createInstrumenter() {
    OpenSearchAttributesGetter dbClientAttributesGetter = new OpenSearchAttributesGetter();

    InstrumenterBuilder<OpenSearchRequest, Object> builder =
        Instrumenter.<OpenSearchRequest, Object>builder(
                GlobalOpenTelemetry.get(),
                "io.opentelemetry.opensearch-java-3.0",
                DbClientSpanNameExtractor.create(dbClientAttributesGetter))
            .addAttributesExtractor(DbClientAttributesExtractor.create(dbClientAttributesGetter))
            .setSpanStatusExtractor((status, request, response, error) -> {
              if (error != null
                  || (response instanceof BulkResponse && ((BulkResponse) response).errors())) {
                status.setStatus(StatusCode.ERROR);
              }
            })
            .setSchemaUrl(DbSchemaUrls.SCHEMA_URL)
            .addOperationMetrics(DbClientMetrics.get());
    setDbClientExceptionEventExtractor(builder);
    return builder.buildInstrumenter(SpanKindExtractor.alwaysClient());
  }

  private OpenSearchSingletons() {}
}
