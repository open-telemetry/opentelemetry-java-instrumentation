/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.sqlclient.v4_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.vertx.sqlclient.impl.PreparedStatement;
import java.util.Collection;
import org.junit.jupiter.api.Test;

class QueryExecutorInstrumentationTest {

  @Test
  void restoresCallDepthWhenBatchSizeThrows() {
    Object queryExecutor = new Object();
    Collection<?> batch = mock(Collection.class);
    RuntimeException failure = new RuntimeException("failure");
    when(batch.size()).thenThrow(failure);

    assertThatThrownBy(
            () ->
                QueryExecutorInstrumentation.QueryAdvice.onEnter(
                    queryExecutor, "executeBatchQuery", new Object[] {"SELECT 1", batch}))
        .isSameAs(failure);
    QueryExecutorInstrumentation.QueryAdvice.onExit(failure, null);

    CallDepth callDepth = CallDepth.forClass(queryExecutor.getClass());
    assertThat(callDepth.getAndIncrement()).isZero();
    assertThat(callDepth.decrementAndGet()).isZero();
  }

  @Test
  void restoresCallDepthWhenPreparedStatementThrows() {
    Object queryExecutor = new Object();
    PreparedStatement statement = mock(PreparedStatement.class);
    RuntimeException failure = new RuntimeException("failure");
    when(statement.sql()).thenThrow(failure);

    assertThatThrownBy(
            () ->
                QueryExecutorInstrumentation.QueryAdvice.onEnter(
                    queryExecutor, "executeExtendedQuery", new Object[] {statement}))
        .isSameAs(failure);
    QueryExecutorInstrumentation.QueryAdvice.onExit(failure, null);

    CallDepth callDepth = CallDepth.forClass(queryExecutor.getClass());
    assertThat(callDepth.getAndIncrement()).isZero();
    assertThat(callDepth.decrementAndGet()).isZero();
  }

  @Test
  void nestedFailurePreservesOuterCallDepth() throws Throwable {
    Object queryExecutor = new Object();
    CallDepth callDepth = CallDepth.forClass(queryExecutor.getClass());
    QueryExecutorInstrumentation.QueryAdvice.AdviceScope outer =
        QueryExecutorInstrumentation.QueryAdvice.onEnter(
            queryExecutor, "executeSimpleQuery", new Object[] {"SELECT 1"});
    try {
      QueryExecutorInstrumentation.QueryAdvice.AdviceScope nested =
          QueryExecutorInstrumentation.QueryAdvice.onEnter(
              queryExecutor, "executeSimpleQuery", new Object[] {"SELECT 1"});
      QueryExecutorInstrumentation.QueryAdvice.onExit(new IllegalStateException("failure"), nested);
      assertThat(callDepth.getAndIncrement()).isEqualTo(1);
      assertThat(callDepth.decrementAndGet()).isEqualTo(1);
    } finally {
      QueryExecutorInstrumentation.QueryAdvice.onExit(null, outer);
    }
    assertThat(callDepth.getAndIncrement()).isZero();
    assertThat(callDepth.decrementAndGet()).isZero();
  }
}
