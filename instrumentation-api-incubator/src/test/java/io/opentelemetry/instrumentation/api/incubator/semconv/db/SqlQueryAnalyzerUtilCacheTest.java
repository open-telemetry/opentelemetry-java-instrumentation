/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.db;

import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;
import io.opentelemetry.instrumentation.api.internal.InstrumenterContext;
import java.util.Collection;
import org.junit.jupiter.api.Test;

class SqlQueryAnalyzerUtilCacheTest {
  private static final SqlDialect DIALECT = SqlDialect.builder().build();

  @Test
  void testSqlAnalysisCaching() {
    String testQuery = "SELECT name FROM test WHERE id = 1";
    SqlClientAttributesGetter<Object, Void> getter =
        new SqlClientAttributesGetter<Object, Void>() {
          @Override
          public String getDbSystemName(Object o) {
            return "testdb";
          }

          @Override
          public String getDbNamespace(Object o) {
            return null;
          }

          @Override
          public Collection<String> getRawQueryTexts(Object request) {
            return singletonList(testQuery);
          }

          @Override
          public SqlDialect getSqlDialect(Object request) {
            return DIALECT;
          }
        };
    SpanNameExtractor<Object> spanNameExtractor = DbClientSpanNameExtractor.create(getter);
    AttributesExtractor<Object, Void> attributesExtractor =
        SqlClientAttributesExtractor.create(getter);

    InstrumenterContext previous = InstrumenterContext.start();
    try {
      assertThat(spanNameExtractor.extract(null)).isEqualTo("SELECT test");
      SqlQuery cached = SqlQueryAnalyzerUtil.analyze(testQuery, DIALECT);
      assertThat(SqlQueryAnalyzerUtil.analyze(testQuery, DIALECT)).isSameAs(cached);

      AttributesBuilder builder = Attributes.builder();
      attributesExtractor.onStart(builder, Context.root(), null);
      assertThat(builder.build().get(DB_QUERY_TEXT))
          .isEqualTo("SELECT name FROM test WHERE id = ?");
    } finally {
      InstrumenterContext.restore(previous);
    }
  }

  @Test
  void analysisCacheIsScopedToInstrumenterCall() {
    String query = "SELECT * FROM test " + new String(new char[10 * 1024]).replace('\0', ' ');
    SqlQuery first;
    InstrumenterContext previous = InstrumenterContext.start();
    try {
      first = SqlQueryAnalyzerUtil.analyze(query, DIALECT);
      assertThat(SqlQueryAnalyzer.isCached(query, DIALECT)).isFalse();
      assertThat(SqlQueryAnalyzerUtil.analyze(query, DIALECT)).isSameAs(first);
    } finally {
      InstrumenterContext.restore(previous);
    }

    assertThat(SqlQueryAnalyzerUtil.analyze(query, DIALECT)).isEqualTo(first).isNotSameAs(first);
  }
}
