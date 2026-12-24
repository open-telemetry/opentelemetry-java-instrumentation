/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.DbExceptionEventExtractors.setDbClientExceptionEventExtractor;
import static java.util.Collections.emptyList;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.SqlClientAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.DbSchemaUrls;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.SpanKindExtractor;
import io.opentelemetry.instrumentation.api.semconv.code.CodeAttributesExtractor;
import io.opentelemetry.instrumentation.api.semconv.code.CodeSpanNameExtractor;
import io.opentelemetry.instrumentation.jdbc.internal.dbinfo.DbInfo;
import java.util.List;
import javax.sql.DataSource;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class JdbcInstrumenterFactory {
  public static final String INSTRUMENTATION_NAME = "io.opentelemetry.jdbc";

  public static Instrumenter<DbRequest, Long> createStatementInstrumenter(
      OpenTelemetry openTelemetry,
      boolean enabled,
      boolean querySanitizationEnabled,
      boolean captureQueryParameters) {
    return createStatementInstrumenter(
        openTelemetry, emptyList(), enabled, querySanitizationEnabled, captureQueryParameters);
  }

  public static Instrumenter<DbRequest, Long> createStatementInstrumenter(
      OpenTelemetry openTelemetry,
      List<? extends AttributesExtractor<? super DbRequest, ? super Long>> extractors,
      boolean enabled,
      boolean querySanitizationEnabled,
      boolean captureQueryParameters) {
    JdbcAttributesGetter getter = new JdbcAttributesGetter();
    InstrumenterBuilder<DbRequest, Long> builder =
        Instrumenter.<DbRequest, Long>builder(
                openTelemetry, INSTRUMENTATION_NAME, DbClientSpanNameExtractor.create(getter))
            .addAttributesExtractor(
                SqlClientAttributesExtractor.builder(getter)
                    .setQuerySanitizationEnabled(querySanitizationEnabled)
                    .setCaptureQueryParameters(captureQueryParameters)
                    .build())
            .addAttributesExtractor(new ReturnedRowsAttributeExtractor())
            .addAttributesExtractors(extractors)
            .setSchemaUrl(DbSchemaUrls.SCHEMA_URL)
            .addOperationMetrics(DbClientMetrics.get())
            .setEnabled(enabled);
    setDbClientExceptionEventExtractor(builder);
    return builder.buildInstrumenter(SpanKindExtractor.alwaysClient());
  }

  public static Instrumenter<DataSource, DbInfo> createDataSourceInstrumenter(
      OpenTelemetry openTelemetry, boolean enabled) {
    DataSourceCodeAttributesGetter getter = new DataSourceCodeAttributesGetter();
    return Instrumenter.<DataSource, DbInfo>builder(
            openTelemetry, INSTRUMENTATION_NAME, CodeSpanNameExtractor.create(getter))
        .addAttributesExtractor(CodeAttributesExtractor.create(getter))
        .addAttributesExtractor(new DataSourceDbAttributesExtractor())
        .setEnabled(enabled)
        .buildInstrumenter();
  }

  public static Instrumenter<DbRequest, Void> createTransactionInstrumenter(
      OpenTelemetry openTelemetry, boolean enabled) {
    return createTransactionInstrumenter(openTelemetry, emptyList(), enabled);
  }

  public static Instrumenter<DbRequest, Void> createTransactionInstrumenter(
      OpenTelemetry openTelemetry,
      List<? extends AttributesExtractor<? super DbRequest, ? super Void>> extractors,
      boolean enabled) {
    InstrumenterBuilder<DbRequest, Void> builder =
        Instrumenter.<DbRequest, Void>builder(
                openTelemetry, INSTRUMENTATION_NAME, DbRequest::getOperationName)
            .addAttributesExtractor(
                SqlClientAttributesExtractor.builder(new JdbcAttributesGetter()).build())
            .addAttributesExtractor(new TransactionAttributeExtractor())
            .addAttributesExtractors(extractors)
            .setSchemaUrl(DbSchemaUrls.SCHEMA_URL)
            .addOperationMetrics(DbClientMetrics.get())
            .setEnabled(enabled);
    setDbClientExceptionEventExtractor(builder);
    return builder.buildInstrumenter(SpanKindExtractor.alwaysClient());
  }

  private JdbcInstrumenterFactory() {}
}
