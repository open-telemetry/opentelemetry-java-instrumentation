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
import static java.sql.ResultSet.CLOSE_CURSORS_AT_COMMIT;
import static java.sql.ResultSet.CONCUR_READ_ONLY;
import static java.sql.ResultSet.HOLD_CURSORS_OVER_COMMIT;
import static java.sql.ResultSet.TYPE_FORWARD_ONLY;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.lang.ref.WeakReference;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Properties;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.apache.derby.jdbc.EmbeddedDriver;
import org.assertj.core.api.ThrowingConsumer;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.sqlite.JDBC;

public abstract class AbstractReturnedRowsTest {

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static final String DATABASE_NAME = "jdbcunittest";
  private static final String QUERY = "SELECT id FROM returned_rows";
  private static final String SPAN_NAME = "SELECT returned_rows";
  private static final ContextKey<Object> CONTEXT_KEY = ContextKey.named("returned-rows-test");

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
    return Stream.of(
        argumentSet(
            "h2",
            "h2database",
            createTable(new Driver().connect("jdbc:h2:mem:" + DATABASE_NAME, null))),
        argumentSet("derby", "derby", createTable(connectDerby())),
        argumentSet(
            "hsqldb",
            "hsqldb",
            createTable(new JDBCDriver().connect("jdbc:hsqldb:mem:" + DATABASE_NAME, null))),
        // sqlite declares next() on a class that does not implement ResultSet
        argumentSet("sqlite", "sqlite", createTable(connectSqlite())),
        // the pool wraps the driver's statements and result sets
        argumentSet("hikari", "h2database", createTable(hikariDataSource.getConnection())));
  }

  private static Connection connectDerby() throws SQLException {
    Properties properties = new Properties();
    properties.put("create", "true");
    return new EmbeddedDriver().connect("jdbc:derby:memory:" + DATABASE_NAME, properties);
  }

  private static Connection connectSqlite() throws SQLException {
    return new JDBC()
        .connect("jdbc:sqlite:file:" + DATABASE_NAME + "?mode=memory", new Properties());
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

  // sqlite is the only test driver that implements abort(), and its abort() does nothing
  @Test
  void testAbort() throws SQLException {
    Connection connection = createTable(connectSqlite());
    cleanup.deferCleanup(connection);
    Connection wrappedConnection = wrap(connection);
    Statement statement = wrappedConnection.createStatement();
    cleanup.deferCleanup(statement);
    testing().clearData();

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = statement.executeQuery(QUERY);
              resultSet.next();
              wrappedConnection.abort(Runnable::run);
              assertThat(wrappedConnection.isClosed()).isFalse();
              resultSet.next();
              resultSet.close();
              resultSet = statement.executeQuery(QUERY);
              while (resultSet.next()) {}
              resultSet.close();
            });

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent"),
                span -> span.hasName(SPAN_NAME).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 2L),
                span -> span.hasName(SPAN_NAME).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 3L)));
  }

  // like a concurrent abort() that ends before the span of the query is added to the connection
  @Test
  void testAbortDuringQuery() throws SQLException {
    Connection h2Connection = new Driver().connect("jdbc:h2:mem:" + DATABASE_NAME, null);
    cleanup.deferCleanup(h2Connection);
    AtomicReference<Connection> wrappedConnection = new AtomicReference<>();
    Statement statement =
        ProxyStatementFactory.proxyStatement((proxy, method, args) -> {
          if (method.getName().equals("executeQuery")) {
            wrappedConnection.get().abort(Runnable::run);
            return new FixedRowsResultSet(1, null);
          }
          return null;
        });
    wrappedConnection.set(
        wrap(
            ProxyStatementFactory.proxy(
                Connection.class,
                (proxy, method, args) -> {
                  switch (method.getName()) {
                    case "createStatement":
                      return statement;
                    // like a driver, aborting a connection closes it
                    case "abort":
                      h2Connection.close();
                      return null;
                    default:
                      return method.invoke(h2Connection, args);
                  }
                })));

    testing()
        .runWithSpan("parent", () -> wrappedConnection.get().createStatement().executeQuery(QUERY));

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent"),
                span -> span.hasName(SPAN_NAME).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 0L)));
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

  // sqlite rejects these calls before it closes the current result set
  @Test
  void testResultSetKeptOnError() throws SQLException {
    Connection connection = createTable(connectSqlite());
    cleanup.deferCleanup(connection);
    Statement statement = wrap(connection).createStatement();
    cleanup.deferCleanup(statement);
    testing().clearData();

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = statement.executeQuery(QUERY);
              resultSet.next();
              assertThatThrownBy(() -> statement.execute(QUERY, new int[] {1}))
                  .isInstanceOf(SQLFeatureNotSupportedException.class);
              resultSet.next();
              assertThatThrownBy(() -> statement.getMoreResults(Statement.CLOSE_ALL_RESULTS))
                  .isInstanceOf(SQLFeatureNotSupportedException.class);
              resultSet.next();
              resultSet.close();
            });

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent"),
                span -> span.hasName(SPAN_NAME).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 3L),
                span -> span.hasName(SPAN_NAME).hasStatus(StatusData.error())));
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

  static Stream<Arguments> commits() throws SQLException {
    return Stream.of(
        argumentSet(
            "commit",
            createTable(connectDerby()),
            (ThrowingConsumer<Connection>) Connection::commit),
        argumentSet(
            "setAutoCommit",
            createTable(connectDerby()),
            (ThrowingConsumer<Connection>) connection -> connection.setAutoCommit(true)));
  }

  // Derby closes the result sets that are not held over commit
  @ParameterizedTest
  @MethodSource("commits")
  void testCommit(Connection connection, ThrowingConsumer<Connection> commit) throws SQLException {
    cleanup.deferCleanup(connection);
    Connection wrappedConnection = wrap(connection);
    wrappedConnection.setAutoCommit(false);
    Statement closedStatement =
        wrappedConnection.createStatement(
            TYPE_FORWARD_ONLY, CONCUR_READ_ONLY, CLOSE_CURSORS_AT_COMMIT);
    cleanup.deferCleanup(closedStatement);
    Statement heldStatement =
        wrappedConnection.createStatement(
            TYPE_FORWARD_ONLY, CONCUR_READ_ONLY, HOLD_CURSORS_OVER_COMMIT);
    cleanup.deferCleanup(heldStatement);

    testing()
        .runWithSpan(
            "parent",
            () -> {
              closedStatement.executeQuery(QUERY).next();
              ResultSet heldResultSet = heldStatement.executeQuery(QUERY);
              heldResultSet.next();
              commit.accept(wrappedConnection);
              assertThat(testing().spans())
                  .satisfiesExactly(
                      span -> assertThat(span).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 1L));
              heldResultSet.next();
              heldResultSet.close();
            });

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent"),
                span -> span.hasName(SPAN_NAME).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 1L),
                span -> span.hasName(SPAN_NAME).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 2L)));
  }

  static Stream<Arguments> rollbacks() throws SQLException {
    return Stream.of(
        argumentSet(
            "rollback",
            createTable(connectDerby()),
            (ThrowingConsumer<Connection>) Connection::rollback),
        argumentSet(
            "rollbackToSavepoint",
            createTable(connectDerby()),
            (ThrowingConsumer<Connection>)
                connection -> connection.rollback(connection.setSavepoint())));
  }

  // Derby also closes the result sets that are held over commit
  @ParameterizedTest
  @MethodSource("rollbacks")
  void testRollback(Connection connection, ThrowingConsumer<Connection> rollback)
      throws SQLException {
    cleanup.deferCleanup(connection);
    Connection wrappedConnection = wrap(connection);
    wrappedConnection.setAutoCommit(false);
    Statement statement =
        wrappedConnection.createStatement(
            TYPE_FORWARD_ONLY, CONCUR_READ_ONLY, HOLD_CURSORS_OVER_COMMIT);
    cleanup.deferCleanup(statement);

    testing()
        .runWithSpan(
            "parent",
            () -> {
              statement.executeQuery(QUERY).next();
              rollback.accept(wrappedConnection);
              assertThat(testing().spans())
                  .satisfiesExactly(
                      span -> assertThat(span).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 1L));
            });
    // Derby does not close a connection while a transaction is active
    wrappedConnection.rollback();

    assertQuerySpan("derby", QUERY, 1);
  }

  @Test
  void testRefusedConnectionClose() throws SQLException {
    Connection connection = createTable(connectDerby());
    cleanup.deferCleanup(connection);
    Connection wrappedConnection = wrap(connection);
    wrappedConnection.setAutoCommit(false);
    Statement statement = wrappedConnection.createStatement();
    cleanup.deferCleanup(statement);
    testing().clearData();

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = statement.executeQuery(QUERY);
              resultSet.next();
              // Derby does not close a connection while a transaction is active
              assertThatThrownBy(wrappedConnection::close).isInstanceOf(SQLException.class);
              resultSet.next();
              resultSet.close();
            });
    wrappedConnection.rollback();

    assertQuerySpan("derby", QUERY, 2);
  }

  @ParameterizedTest
  @MethodSource("connections")
  void testEndedSpanReleased(String system, Connection connection)
      throws InterruptedException, SQLException, TimeoutException {
    cleanup.deferCleanup(connection);
    Statement statement = wrap(connection).createStatement();
    cleanup.deferCleanup(statement);

    WeakReference<Object> contextValue =
        testing()
            .runWithSpan(
                "parent",
                () -> {
                  Object value = new Object();
                  try (Scope ignored = Context.current().with(CONTEXT_KEY, value).makeCurrent()) {
                    statement.executeQuery(QUERY).close();
                  }
                  return new WeakReference<>(value);
                });

    assertQuerySpan(system, QUERY, 0);
    // the statement keeps the span until it is executed again or closed
    GcUtils.awaitGc(contextValue, Duration.ofSeconds(10));
  }

  @Test
  void testNextError() throws SQLException {
    SQLException error = new SQLException("test");
    Statement statement =
        createConnectionReturning(new FixedRowsResultSet(1, error)).createStatement();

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

  @ParameterizedTest
  @ValueSource(classes = {ResultSet.class, Statement.class, Connection.class})
  void testCloseError(Class<?> closed) throws SQLException {
    // unchecked, because SimpleResultSet.close() does not declare SQLException
    IllegalStateException error = new IllegalStateException("test");
    Connection connection =
        createConnectionReturning(
            new FixedRowsResultSet(1, null) {
              // closes first, because a failing connection close ends only the spans of closed
              // result sets
              @Override
              public void close() {
                super.close();
                throw error;
              }
            });
    Statement statement = connection.createStatement();

    testing()
        .runWithSpan(
            "parent",
            () -> {
              ResultSet resultSet = statement.executeQuery(QUERY);
              resultSet.next();
              AutoCloseable closeable =
                  closed == ResultSet.class
                      ? resultSet
                      : closed == Statement.class ? statement : connection;
              assertThatThrownBy(closeable::close).isSameAs(error);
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
        createConnectionReturning(new FixedRowsResultSet(1, null), new FixedRowsResultSet(2, null))
            .createStatement();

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

  // returns a connection whose statement's executeQuery() returns the first of the given result
  // sets, and whose getMoreResults() moves to the next one
  private Connection createConnectionReturning(ResultSet... resultSets) throws SQLException {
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
            // like a driver, closing a statement closes its current result set
            case "close":
              resultSets[current.get()].close();
              return null;
            default:
              return null;
          }
        });
    Connection connection =
        ProxyStatementFactory.proxy(
            Connection.class,
            (proxy, method, args) -> {
              switch (method.getName()) {
                case "createStatement":
                  return statement;
                // like a driver, closing a connection closes its statements
                case "close":
                  statement.close();
                  return null;
                default:
                  return method.invoke(h2Connection, args);
              }
            });
    return wrap(connection);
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
