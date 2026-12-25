/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static io.opentelemetry.instrumentation.jdbc.internal.JdbcInstrumenterFactory.createStatementInstrumenter;
import static io.opentelemetry.instrumentation.jdbc.internal.JdbcInstrumenterFactory.createTransactionInstrumenter;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.SqlCommenter;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.jdbc.TestConnection;
import io.opentelemetry.instrumentation.jdbc.internal.dbinfo.DbInfo;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.lang.ref.WeakReference;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OpenTelemetryConnectionTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static final List<String> executedSql = new ArrayList<>();

  @BeforeEach
  void resetTest() {
    executedSql.clear();
  }

  @SuppressWarnings("unchecked")
  @Test
  void testVerifyCreateStatementReturnsOtelWrapper() throws SQLException {
    OpenTelemetry openTelemetry = OpenTelemetry.propagating(ContextPropagators.noop());
    OpenTelemetryConnection connection =
        getConnection(openTelemetry, new TestConnection(executedSql::add), false);
    cleanup.deferCleanup(connection);

    assertThat(connection.createStatement()).isInstanceOf(OpenTelemetryStatement.class);
    assertThat(connection.createStatement(0, 0)).isInstanceOf(OpenTelemetryStatement.class);
    assertThat(connection.createStatement(0, 0, 0)).isInstanceOf(OpenTelemetryStatement.class);
    assertThat(((OpenTelemetryStatement<Statement>) connection.createStatement()).instrumenter)
        .isEqualTo(connection.statementInstrumenter);
  }

  @SuppressWarnings("unchecked")
  @Test
  void testVerifyPrepareStatementReturnsOtelWrapper() throws SQLException {
    OpenTelemetry openTelemetry = OpenTelemetry.propagating(ContextPropagators.noop());
    OpenTelemetryConnection connection =
        getConnection(openTelemetry, new TestConnection(executedSql::add), false);
    cleanup.deferCleanup(connection);

    String query = "SELECT * FROM users";

    assertThat(connection.prepareStatement(query))
        .isInstanceOf(OpenTelemetryPreparedStatement.class);
    assertThat(connection.prepareStatement(query, new int[] {0}))
        .isInstanceOf(OpenTelemetryPreparedStatement.class);
    assertThat(connection.prepareStatement(query, new String[] {"id"}))
        .isInstanceOf(OpenTelemetryPreparedStatement.class);
    assertThat(connection.prepareStatement(query, 0))
        .isInstanceOf(OpenTelemetryPreparedStatement.class);
    assertThat(connection.prepareStatement(query, 0, 0))
        .isInstanceOf(OpenTelemetryPreparedStatement.class);
    assertThat(connection.prepareStatement(query, 0, 0, 0))
        .isInstanceOf(OpenTelemetryPreparedStatement.class);
    assertThat(
            ((OpenTelemetryStatement<Statement>) connection.prepareStatement(query)).instrumenter)
        .isEqualTo(connection.statementInstrumenter);
  }

  @SuppressWarnings("unchecked")
  @Test
  void testVerifyPrepareCallReturnsOtelWrapper() throws SQLException {
    OpenTelemetry openTelemetry = OpenTelemetry.propagating(ContextPropagators.noop());
    OpenTelemetryConnection connection =
        getConnection(openTelemetry, new TestConnection(executedSql::add), false);
    cleanup.deferCleanup(connection);

    String query = "SELECT * FROM users";

    assertThat(connection.prepareCall(query)).isInstanceOf(OpenTelemetryCallableStatement.class);

    assertThat(connection.prepareCall(query)).isInstanceOf(OpenTelemetryCallableStatement.class);
    assertThat(connection.prepareCall(query, 0, 0))
        .isInstanceOf(OpenTelemetryCallableStatement.class);
    assertThat(connection.prepareCall(query, 0, 0, 0))
        .isInstanceOf(OpenTelemetryCallableStatement.class);
    assertThat(((OpenTelemetryStatement<Statement>) connection.prepareCall(query)).instrumenter)
        .isEqualTo(connection.statementInstrumenter);
  }

  // the span of a query whose statement is not closed is collected with the statement
  @Test
  @EnabledForJreRange(min = JRE.JAVA_21)
  void testCollectedSpanRemovedOnVirtualThread() throws Exception {
    OpenTelemetry openTelemetry = OpenTelemetry.propagating(ContextPropagators.noop());
    OpenTelemetryConnection connection =
        getConnection(openTelemetry, new TestConnection(executedSql::add), true);
    cleanup.deferCleanup(connection);
    ExecutorService executor =
        (ExecutorService) Executors.class.getMethod("newVirtualThreadPerTaskExecutor").invoke(null);
    cleanup.deferCleanup(executor::shutdown);

    executor
        .submit(() -> {
          Statement statement = connection.createStatement();
          statement.executeQuery("SELECT 1");
          WeakReference<Statement> statementReference = new WeakReference<>(statement);
          statement = null;
          GcUtils.awaitGc(statementReference, Duration.ofSeconds(10));
          await()
              .pollInSameThread()
              .untilAsserted(() -> assertThat(connection.resultSetSpans.size()).isZero());
          return null;
        })
        .get();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void testAbortWhenIsClosedFails(boolean captureResponseReturnedRows) throws SQLException {
    OpenTelemetry openTelemetry = OpenTelemetry.propagating(ContextPropagators.noop());
    Connection delegate =
        new TestConnection() {
          @Override
          public boolean isClosed() throws SQLException {
            throw new SQLException("test");
          }
        };
    OpenTelemetryConnection connection =
        getConnection(openTelemetry, delegate, captureResponseReturnedRows);

    connection.abort(Runnable::run);
  }

  private static DbInfo getDbInfo() {
    return DbInfo.builder().dbSystemName("my_system").dbNamespace("my_name").build();
  }

  private static OpenTelemetryConnection getConnection(
      OpenTelemetry openTelemetry, Connection delegate, boolean captureResponseReturnedRows) {
    Instrumenter<DbRequest, Long> statementInstrumenter =
        createStatementInstrumenter(
            openTelemetry,
            /* enabled= */ true,
            /* querySanitizationEnabled= */ true,
            /* captureQueryParameters= */ false);
    Instrumenter<DbRequest, Void> transactionInstrumenter =
        createTransactionInstrumenter(openTelemetry, true);
    DbInfo dbInfo = getDbInfo();
    return new OpenTelemetryConnection(
        delegate,
        dbInfo,
        statementInstrumenter,
        transactionInstrumenter,
        false,
        captureResponseReturnedRows,
        SqlCommenter.noop());
  }
}
