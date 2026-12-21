/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.sqlclient.v4_0;

import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import io.vertx.sqlclient.Pool;
import io.vertx.sqlclient.SqlConnectOptions;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class PoolInstrumentationTest {

  @AfterEach
  void clearCurrentClientInfoReference() {
    VertxSqlClientSingletons.setCurrentClientInfoReference(null);
  }

  @Test
  void poolCompletionClearsReferenceBeforeOptionsThrow() {
    SqlConnectOptions options = spy(new SqlConnectOptions());
    Pool pool = mock(Pool.class);
    PoolInstrumentation.PoolConstructionState state =
        PoolInstrumentation.PoolAdvice.onEnter(options, "io.vertx.pgclient.PgPool");
    assertThat(VertxSqlClientSingletons.getCurrentClientInfoReference())
        .isSameAs(state.getInfoReference());
    RuntimeException failure = new IllegalStateException("options failure");
    when(options.getDatabase())
        .thenAnswer(invocation -> {
          assertThat(VertxSqlClientSingletons.getCurrentClientInfoReference()).isNull();
          throw failure;
        });

    assertThatThrownBy(() -> PoolInstrumentation.PoolAdvice.onExit(pool, options, state))
        .isSameAs(failure);
    assertThat(VertxSqlClientSingletons.getCurrentClientInfoReference()).isNull();
  }

  @Test
  void serverListCompletionClearsReferenceBeforeListThrows() {
    List<SqlConnectOptions> databases =
        spy(new ArrayList<>(singletonList(new SqlConnectOptions())));
    Pool pool = mock(Pool.class);
    PoolInstrumentation.PoolConstructionState state =
        PoolInstrumentation.ServerListAdvice.onEnter(databases, "io.vertx.pgclient.PgPool");
    assertThat(VertxSqlClientSingletons.getCurrentClientInfoReference())
        .isSameAs(state.getInfoReference());
    RuntimeException failure = new IllegalStateException("list failure");
    when(databases.isEmpty())
        .thenAnswer(invocation -> {
          assertThat(VertxSqlClientSingletons.getCurrentClientInfoReference()).isNull();
          throw failure;
        });

    assertThatThrownBy(() -> PoolInstrumentation.ServerListAdvice.onExit(pool, databases, state))
        .isSameAs(failure);
    assertThat(VertxSqlClientSingletons.getCurrentClientInfoReference()).isNull();
  }
}
