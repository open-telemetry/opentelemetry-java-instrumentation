/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.datasource;

import static io.opentelemetry.instrumentation.testing.junit.db.DbClientMetricsTestUtil.assertDurationMetric;
import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeSchemaUrl;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_BATCH_SIZE;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_SUMMARY;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.DbAttributes.DbSystemNameValues.POSTGRESQL;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.IBM_DB2;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import com.ibm.as400.access.AS400JDBCDatabaseMetaData;
import io.opentelemetry.instrumentation.jdbc.internal.OpenTelemetryConnection;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.semconv.SchemaUrls;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.Properties;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

class JdbcTelemetryTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Test
  void buildWithDefaults() throws SQLException {
    JdbcTelemetry telemetry = JdbcTelemetry.builder(testing.getOpenTelemetry()).build();
    DataSource dataSource = telemetry.instrument(new TestDataSource());

    testing.runWithSpan(
        "parent", () -> dataSource.getConnection().createStatement().execute("SELECT 1;"));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span ->
                span.hasName("SELECT")
                    .hasAttribute(equalTo(DB_QUERY_TEXT, "SELECT ?;"))
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))));

    assertDurationMetric(
        testing,
        "io.opentelemetry.jdbc",
        DB_NAMESPACE,
        DB_QUERY_SUMMARY,
        DB_SYSTEM_NAME,
        SERVER_ADDRESS);
    testing.waitAndAssertMetrics(
        "io.opentelemetry.jdbc",
        metric ->
            metric
                .hasName("db.client.operation.duration")
                .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0)));
  }

  @ParameterizedTest
  @MethodSource("groupTargets")
  void groupTargetUsesNormalizedPorts(String url, String expectedAddress) throws SQLException {
    JdbcTelemetry telemetry = JdbcTelemetry.builder(testing.getOpenTelemetry()).build();
    DataSource dataSource = telemetry.instrument(new TestDataSource(url));

    testing.runWithSpan(
        "parent", () -> dataSource.getConnection().createStatement().execute("SELECT 1;"));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span ->
                span.hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, POSTGRESQL),
                    equalTo(DB_NAMESPACE, "dbname"),
                    equalTo(DB_QUERY_TEXT, "SELECT ?;"),
                    equalTo(DB_QUERY_SUMMARY, "SELECT"),
                    equalTo(SERVER_ADDRESS, expectedAddress))));
  }

  private static Stream<Arguments> groupTargets() {
    return Stream.of(
        argumentSet(
            "default ports",
            "jdbc:postgresql://pg.host1,pg.host2:5432/dbname",
            "pg.host1,pg.host2"),
        argumentSet(
            "shared non-default port",
            "jdbc:postgresql://pg.host1:15432,pg.host2:15432/dbname",
            "pg.host1:15432,pg.host2:15432"),
        argumentSet(
            "mixed ports",
            "jdbc:postgresql://pg.host1:5432,pg.host2:15432/dbname",
            "pg.host1:5432,pg.host2:15432"));
  }

  @Test
  void spanNameFallsBackToGroupTarget() throws SQLException {
    JdbcTelemetry telemetry = JdbcTelemetry.builder(testing.getOpenTelemetry()).build();
    DataSource dataSource =
        telemetry.instrument(new TestDataSource("jdbc:postgresql://pg.host1:15432,pg.host2:15432"));

    testing.runWithSpan(
        "parent", () -> dataSource.getConnection().createStatement().execute("invalid"));

    // span naming is unchanged: a query that has no summary and no namespace falls back to
    // server.address, which now holds the whole configured target
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"), span -> span.hasName("pg.host1:15432,pg.host2:15432")));
  }

  @ParameterizedTest
  @MethodSource("errorCodes")
  void error(int errorCode, String sqlState, String expectedErrorType, String expectedStatusCode)
      throws SQLException {

    JdbcTelemetry telemetry = JdbcTelemetry.builder(testing.getOpenTelemetry()).build();
    DataSource source = spy(new TestDataSource());
    Connection connection = spy(source.getConnection());
    Statement statement = spy(connection.createStatement());
    when(source.getConnection()).thenReturn(connection);
    when(connection.createStatement()).thenReturn(statement);
    doThrow(new SQLException("BOOM", sqlState, errorCode))
        .when(statement)
        .execute(Mockito.anyString());
    DataSource dataSource = telemetry.instrument(source);

    assertThatCode(() ->
            testing.runWithSpan(
                "parent", () -> dataSource.getConnection().createStatement().execute("SELECT 1;")))
        .isInstanceOf(SQLException.class);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span ->
                span.hasName("SELECT")
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, POSTGRESQL),
                        equalTo(DB_NAMESPACE, "dbname"),
                        equalTo(DB_QUERY_TEXT, "SELECT ?;"),
                        equalTo(DB_QUERY_SUMMARY, "SELECT"),
                        equalTo(SERVER_ADDRESS, "127.0.0.1"),
                        equalTo(ERROR_TYPE, expectedErrorType),
                        equalTo(DB_RESPONSE_STATUS_CODE, expectedStatusCode))));

    if (expectedStatusCode == null) {
      assertDurationMetric(
          testing,
          "io.opentelemetry.jdbc",
          DB_NAMESPACE,
          DB_QUERY_SUMMARY,
          DB_SYSTEM_NAME,
          ERROR_TYPE,
          SERVER_ADDRESS);
    } else {
      assertDurationMetric(
          testing,
          "io.opentelemetry.jdbc",
          DB_NAMESPACE,
          DB_QUERY_SUMMARY,
          DB_SYSTEM_NAME,
          DB_RESPONSE_STATUS_CODE,
          ERROR_TYPE,
          SERVER_ADDRESS);
    }
    testing.waitAndAssertMetrics(
        "io.opentelemetry.jdbc",
        metric ->
            metric
                .hasName("db.client.operation.duration")
                .hasHistogramPointsSatisfying(
                    point -> point.hasAttribute(ERROR_TYPE, expectedErrorType)));
  }

  @ParameterizedTest
  @MethodSource("toolboxMetadataCases")
  void reportsToolboxSqlStateWithMetadataWrappers(boolean wrapMetadata, boolean clientInfoSupported)
      throws SQLException {
    DataSource pool = mock(DataSource.class);
    Connection pooledConnection = mock(Connection.class);
    DatabaseMetaData toolboxMetadata = mock(AS400JDBCDatabaseMetaData.class);
    DatabaseMetaData metadata = wrapMetadata ? mock(DatabaseMetaData.class) : toolboxMetadata;
    Statement statement = mock(Statement.class);
    SQLException failure = new SQLException("Connection failed", "08001", -99999);
    when(pool.getConnection()).thenReturn(pooledConnection);
    when(pooledConnection.getMetaData()).thenReturn(metadata);
    when(metadata.getURL()).thenReturn("jdbc:as400://example.com/db");
    when(metadata.isWrapperFor(DatabaseMetaData.class)).thenReturn(true);
    if (wrapMetadata) {
      when(metadata.unwrap(DatabaseMetaData.class)).thenReturn(toolboxMetadata);
    } else {
      when(metadata.unwrap(DatabaseMetaData.class))
          .thenThrow(new SQLFeatureNotSupportedException());
    }
    if (clientInfoSupported) {
      when(pooledConnection.getClientInfo()).thenReturn(new Properties());
    } else {
      when(pooledConnection.getClientInfo()).thenThrow(new SQLFeatureNotSupportedException());
    }
    when(pooledConnection.createStatement()).thenReturn(statement);
    when(statement.execute("SELECT 1")).thenThrow(failure);
    DataSource dataSource = JdbcTelemetry.create(testing.getOpenTelemetry()).instrument(pool);
    try (Connection connection = dataSource.getConnection();
        Statement tracedStatement = connection.createStatement()) {
      assertThatThrownBy(() -> tracedStatement.execute("SELECT 1")).isSameAs(failure);
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("SELECT")
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, IBM_DB2),
                    equalTo(DB_NAMESPACE, "db"),
                    equalTo(DB_QUERY_TEXT, "SELECT ?"),
                    equalTo(DB_QUERY_SUMMARY, "SELECT"),
                    equalTo(SERVER_ADDRESS, "example.com"),
                    equalTo(ERROR_TYPE, "08001"),
                    equalTo(DB_RESPONSE_STATUS_CODE, "08001"))));
  }

  private static Stream<Arguments> toolboxMetadataCases() {
    return Stream.of(
        argumentSet("pooled metadata", true, true),
        argumentSet("pooled metadata without client info", true, false),
        argumentSet("original Toolbox metadata when unwrap fails", false, true));
  }

  private static Stream<Arguments> errorCodes() {
    return Stream.of(
        argumentSet("positive vendor code", 42, "42601", "42601", "42601"),
        argumentSet("negative vendor code", -42, null, "-42", "-42"),
        argumentSet("SQLSTATE with zero vendor code", 0, "42601", "42601", "42601"),
        argumentSet(
            "null SQLSTATE falls back to exception class",
            0,
            null,
            SQLException.class.getName(),
            null),
        argumentSet(
            "empty SQLSTATE falls back to exception class",
            0,
            "",
            SQLException.class.getName(),
            null),
        argumentSet(
            "successful completion SQLSTATE falls back to exception type",
            0,
            "00000",
            SQLException.class.getName(),
            "00000"));
  }

  @Test
  void buildWithAllInstrumentersDisabled() throws SQLException {
    JdbcTelemetry telemetry =
        JdbcTelemetry.builder(testing.getOpenTelemetry())
            .setDataSourceInstrumenterEnabled(false)
            .setStatementInstrumenterEnabled(false)
            .setTransactionInstrumenterEnabled(false)
            .build();

    DataSource dataSource = telemetry.instrument(new TestDataSource());

    testing.runWithSpan(
        "parent", () -> dataSource.getConnection().createStatement().execute("SELECT 1;"));

    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("parent")));
  }

  @Test
  void buildWithDataSourceInstrumenterDisabled() throws SQLException {
    JdbcTelemetry telemetry =
        JdbcTelemetry.builder(testing.getOpenTelemetry())
            .setDataSourceInstrumenterEnabled(false)
            .build();

    DataSource dataSource = telemetry.instrument(new TestDataSource());

    testing.runWithSpan(
        "parent", () -> dataSource.getConnection().createStatement().execute("SELECT 1;"));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"), span -> span.hasName("SELECT")));
  }

  @Test
  void buildWithStatementInstrumenterDisabled() throws SQLException {
    JdbcTelemetry telemetry =
        JdbcTelemetry.builder(testing.getOpenTelemetry())
            .setDataSourceInstrumenterEnabled(true)
            .setStatementInstrumenterEnabled(false)
            .build();

    DataSource dataSource = telemetry.instrument(new TestDataSource());

    testing.runWithSpan(
        "parent", () -> dataSource.getConnection().createStatement().execute("SELECT 1;"));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"), span -> span.hasName("TestDataSource.getConnection")));
  }

  @Test
  void buildWithTransactionInstrumenterEnabled() throws SQLException {
    JdbcTelemetry telemetry =
        JdbcTelemetry.builder(testing.getOpenTelemetry())
            .setTransactionInstrumenterEnabled(true)
            .build();

    DataSource dataSource = telemetry.instrument(new TestDataSource());

    testing.runWithSpan(
        "parent",
        () -> {
          Connection connection = dataSource.getConnection();
          connection.commit();
          connection.rollback();
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span -> span.hasName("COMMIT"),
            span -> span.hasName("ROLLBACK")));
  }

  @Test
  void transactionMetrics() throws SQLException {
    JdbcTelemetry telemetry =
        JdbcTelemetry.builder(testing.getOpenTelemetry())
            .setTransactionInstrumenterEnabled(true)
            .build();

    DataSource dataSource = telemetry.instrument(new TestDataSource());

    testing.runWithSpan("parent", () -> dataSource.getConnection().commit());

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span -> span.hasName("COMMIT").satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))));

    assertDurationMetric(
        testing,
        "io.opentelemetry.jdbc",
        DB_NAMESPACE,
        DB_OPERATION_NAME,
        DB_SYSTEM_NAME,
        SERVER_ADDRESS);
    testing.waitAndAssertMetrics(
        "io.opentelemetry.jdbc",
        metric ->
            metric
                .hasName("db.client.operation.duration")
                .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0)));
  }

  @Test
  void buildWithSanitizationDisabled() throws SQLException {
    JdbcTelemetry telemetry =
        JdbcTelemetry.builder(testing.getOpenTelemetry())
            .setQuerySanitizationEnabled(false)
            .build();

    DataSource dataSource = telemetry.instrument(new TestDataSource());

    testing.runWithSpan(
        "parent", () -> dataSource.getConnection().createStatement().execute("SELECT 1;"));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span -> span.hasName("SELECT").hasAttribute(equalTo(DB_QUERY_TEXT, "SELECT 1;"))));
  }

  @Test
  void statementReturnsWrappedConnection() throws SQLException {
    JdbcTelemetry telemetry = JdbcTelemetry.builder(testing.getOpenTelemetry()).build();
    DataSource dataSource = telemetry.instrument(new TestDataSource());
    Connection connection = dataSource.getConnection();
    Statement statement = connection.createStatement();
    assertThat(statement.getConnection()).isInstanceOf(OpenTelemetryConnection.class);
    PreparedStatement preparedStatement = connection.prepareStatement("SELECT 1");
    assertThat(preparedStatement.getConnection()).isInstanceOf(OpenTelemetryConnection.class);
    CallableStatement callableStatement = connection.prepareCall("SELECT 1");
    assertThat(callableStatement.getConnection()).isInstanceOf(OpenTelemetryConnection.class);
  }

  @Test
  void batchStatement() throws SQLException {
    JdbcTelemetry telemetry = JdbcTelemetry.builder(testing.getOpenTelemetry()).build();
    DataSource dataSource = telemetry.instrument(new TestDataSource());

    testing.runWithSpan(
        "parent",
        () -> {
          Statement statement = dataSource.getConnection().createStatement();
          statement.addBatch("INSERT INTO invalid VALUES(1)");
          statement.clearBatch();
          statement.addBatch("INSERT INTO test VALUES(1)");
          statement.addBatch("INSERT INTO test VALUES(2)");
          statement.executeBatch();
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span ->
                span.hasName("BATCH INSERT test")
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, POSTGRESQL),
                        equalTo(DB_NAMESPACE, "dbname"),
                        equalTo(DB_QUERY_TEXT, "INSERT INTO test VALUES(?)"),
                        equalTo(DB_OPERATION_BATCH_SIZE, 2L),
                        equalTo(DB_QUERY_SUMMARY, "BATCH INSERT test"),
                        equalTo(SERVER_ADDRESS, "127.0.0.1"))));
  }
}
