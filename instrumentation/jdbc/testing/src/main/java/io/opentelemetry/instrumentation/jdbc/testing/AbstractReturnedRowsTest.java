/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.testing;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_SUMMARY;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DB_RESPONSE_RETURNED_ROWS;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.apache.derby.jdbc.EmbeddedDriver;
import org.h2.Driver;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.SimpleResultSet;
import org.hsqldb.jdbc.JDBCDriver;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.sqlite.JDBC;

public abstract class AbstractReturnedRowsTest {

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static final String DATABASE_NAME = "jdbcunittest";
  private static final String QUERY = "SELECT id FROM returned_rows";
  private static final String SPAN_NAME = "SELECT returned_rows";

  private static HikariDataSource hikariDataSource;

  protected abstract InstrumentationExtension testing();

  protected Connection wrap(Connection connection) throws SQLException {
    return connection;
  }

  @BeforeAll
  static void setUp() {
    // not a jdbc url, because other tests in the same JVM deregister the drivers from DriverManager
    JdbcDataSource h2DataSource = new JdbcDataSource();
    h2DataSource.setURL("jdbc:h2:mem:" + DATABASE_NAME);
    HikariConfig config = new HikariConfig();
    config.setDataSource(h2DataSource);
    hikariDataSource = new HikariDataSource(config);
  }

  @AfterAll
  static void tearDown() {
    hikariDataSource.close();
  }

  static Stream<Arguments> connections() throws SQLException {
    Properties derbyProperties = new Properties();
    derbyProperties.put("create", "true");
    return Stream.of(
        argumentSet(
            "h2",
            "h2database",
            createTable(new Driver().connect("jdbc:h2:mem:" + DATABASE_NAME, null))),
        argumentSet(
            "derby",
            "derby",
            createTable(
                new EmbeddedDriver()
                    .connect("jdbc:derby:memory:" + DATABASE_NAME, derbyProperties))),
        argumentSet(
            "hsqldb",
            "hsqldb",
            createTable(new JDBCDriver().connect("jdbc:hsqldb:mem:" + DATABASE_NAME, null))),
        // sqlite declares next() on a class that does not implement ResultSet
        argumentSet(
            "sqlite",
            "sqlite",
            createTable(
                new JDBC()
                    .connect(
                        "jdbc:sqlite:file:" + DATABASE_NAME + "?mode=memory", new Properties()))),
        // the pool wraps the driver's statements and result sets
        argumentSet("hikari", "h2database", createTable(hikariDataSource.getConnection())));
  }

  private static Connection createTable(Connection connection) throws SQLException {
    try (Statement statement = connection.createStatement()) {
      try {
        statement.execute("DROP TABLE returned_rows");
      } catch (SQLException ignored) {
        // the table does not exist yet
      }
      statement.execute("CREATE TABLE returned_rows (id INT)");
      statement.execute("INSERT INTO returned_rows VALUES (1), (2), (3)");
    }
    return connection;
  }

  @ParameterizedTest
  @MethodSource("connections")
  void testStatementQuery(String system, Connection connection) throws SQLException {
    cleanup.deferCleanup(connection);
    Statement statement = wrap(connection).createStatement();
    cleanup.deferCleanup(statement);

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = statement.executeQuery(QUERY);
              while (resultSet.next()) {}
              assertThat(testing().spans()).isEmpty();
              resultSet.close();
            });

    assertQuerySpan(system, QUERY, 3);
  }

  @ParameterizedTest
  @MethodSource("connections")
  void testPreparedStatementQuery(String system, Connection connection) throws SQLException {
    cleanup.deferCleanup(connection);
    PreparedStatement statement = wrap(connection).prepareStatement(QUERY);
    cleanup.deferCleanup(statement);

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = statement.executeQuery();
              resultSet.next();
              resultSet.close();
            });

    assertQuerySpan(system, QUERY, 1);
  }

  @ParameterizedTest
  @MethodSource("connections")
  void testEmptyResult(String system, Connection connection) throws SQLException {
    cleanup.deferCleanup(connection);
    String query = "SELECT id FROM returned_rows WHERE id > 3";
    PreparedStatement statement = wrap(connection).prepareStatement(query);
    cleanup.deferCleanup(statement);

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = statement.executeQuery();
              assertThat(resultSet.next()).isFalse();
              resultSet.close();
            });

    assertQuerySpan(system, query, 0);
  }

  @ParameterizedTest
  @MethodSource("connections")
  void testStatementClose(String system, Connection connection) throws SQLException {
    cleanup.deferCleanup(connection);
    Statement statement = wrap(connection).createStatement();

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = statement.executeQuery(QUERY);
              resultSet.next();
              resultSet.next();
              statement.close();
            });

    assertQuerySpan(system, QUERY, 2);
  }

  @ParameterizedTest
  @MethodSource("connections")
  void testConnectionClose(String system, Connection connection) throws SQLException {
    Connection wrappedConnection = wrap(connection);

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = wrappedConnection.createStatement().executeQuery(QUERY);
              resultSet.next();
              wrappedConnection.close();
            });

    assertQuerySpan(system, QUERY, 1);
  }

  @ParameterizedTest
  @MethodSource("connections")
  void testExecuteAgain(String system, Connection connection) throws SQLException {
    cleanup.deferCleanup(connection);
    Statement statement = wrap(connection).createStatement();
    cleanup.deferCleanup(statement);

    testing()
        .runWithSpan(
            "parent",
            () -> {
              statement.executeQuery(QUERY).next();
              ResultSet resultSet = statement.executeQuery(QUERY);
              while (resultSet.next()) {}
              resultSet.close();
            });

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent"),
                span -> span.hasName(SPAN_NAME).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 1L),
                span -> span.hasName(SPAN_NAME).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 3L)));
  }

  @ParameterizedTest
  @MethodSource("connections")
  void testGetResultSet(String system, Connection connection) throws SQLException {
    cleanup.deferCleanup(connection);
    // these drivers return the result set of executeQuery() only once
    Assumptions.assumeFalse(system.equals("hsqldb") || system.equals("sqlite"));
    Statement statement = wrap(connection).createStatement();
    cleanup.deferCleanup(statement);

    testing()
        .runWithSpan(
            "parent",
            () -> {
              statement.executeQuery(QUERY);
              ResultSet resultSet = statement.getResultSet();
              while (resultSet.next()) {}
              resultSet.close();
            });

    assertQuerySpan(system, QUERY, 3);
  }

  @ParameterizedTest
  @MethodSource("connections")
  void testCloseTwice(String system, Connection connection) throws SQLException {
    cleanup.deferCleanup(connection);
    Statement statement = wrap(connection).createStatement();

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = statement.executeQuery(QUERY);
              resultSet.next();
              resultSet.close();
              resultSet.close();
              statement.close();
            });

    assertQuerySpan(system, QUERY, 1);
    testing()
        .waitAndAssertMetrics(
            "io.opentelemetry.jdbc",
            metric ->
                metric
                    .hasName("db.client.operation.duration")
                    .hasHistogramSatisfying(
                        histogram -> histogram.hasPointsSatisfying(point -> point.hasCount(1))));
  }

  @Test
  void testNextError() throws SQLException {
    SQLException error = new SQLException("test");
    Statement statement = createStatementReturning(new FixedRowsResultSet(1, error));

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = statement.executeQuery(QUERY);
              resultSet.next();
              assertThatThrownBy(resultSet::next).isSameAs(error);
              statement.close();
            });

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent"),
                span ->
                    span.hasName(SPAN_NAME)
                        .hasStatus(StatusData.error())
                        .hasAttribute(DB_RESPONSE_RETURNED_ROWS, 1L)));
  }

  @Test
  void testGetMoreResults() throws SQLException {
    Statement statement =
        createStatementReturning(new FixedRowsResultSet(1, null), new FixedRowsResultSet(2, null));

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = statement.executeQuery(QUERY);
              while (resultSet.next()) {}
              statement.getMoreResults();
              resultSet = statement.getResultSet();
              while (resultSet.next()) {}
              statement.close();
            });

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent"),
                span -> span.hasName(SPAN_NAME).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 1L)));
  }

  private void assertQuerySpan(String system, String queryText, long returnedRows) {
    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
                span ->
                    span.hasName(SPAN_NAME)
                        .hasKind(SpanKind.CLIENT)
                        .hasParent(trace.getSpan(0))
                        .hasAttributesSatisfyingExactly(
                            equalTo(DB_SYSTEM_NAME, system),
                            equalTo(DB_NAMESPACE, DATABASE_NAME),
                            equalTo(DB_QUERY_TEXT, queryText),
                            equalTo(DB_QUERY_SUMMARY, SPAN_NAME),
                            equalTo(DB_RESPONSE_RETURNED_ROWS, returnedRows))));
  }

  // returns a statement whose executeQuery() returns the first of the given result sets, and whose
  // getMoreResults() moves to the next one
  private Statement createStatementReturning(ResultSet... resultSets) throws SQLException {
    Connection h2Connection = new Driver().connect("jdbc:h2:mem:" + DATABASE_NAME, null);
    cleanup.deferCleanup(h2Connection);
    AtomicInteger current = new AtomicInteger();
    Statement statement =
        ProxyStatementFactory.proxyStatement((proxy, method, args) -> {
          switch (method.getName()) {
            case "executeQuery":
              return resultSets[0];
            case "getMoreResults":
              return current.incrementAndGet() < resultSets.length;
            case "getResultSet":
              return resultSets[current.get()];
            default:
              return null;
          }
        });
    Connection connection =
        ProxyStatementFactory.proxy(
            Connection.class,
            (proxy, method, args) ->
                method.getName().equals("createStatement")
                    ? statement
                    : method.invoke(h2Connection, args));
    return wrap(connection).createStatement();
  }

  // SimpleResultSet provides the ResultSet methods that the tests don't use
  private static class FixedRowsResultSet extends SimpleResultSet {
    private int rows;
    private final SQLException error;

    FixedRowsResultSet(int rows, SQLException error) {
      this.rows = rows;
      this.error = error;
    }

    @Override
    public boolean next() throws SQLException {
      if (rows > 0) {
        rows--;
        return true;
      }
      if (error != null) {
        throw error;
      }
      return false;
    }
  }
}
