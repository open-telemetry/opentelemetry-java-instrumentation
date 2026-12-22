/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static io.opentelemetry.semconv.DbAttributes.DbSystemNameValues.MARIADB;
import static io.opentelemetry.semconv.DbAttributes.DbSystemNameValues.MICROSOFT_SQL_SERVER;
import static io.opentelemetry.semconv.DbAttributes.DbSystemNameValues.MYSQL;
import static io.opentelemetry.semconv.DbAttributes.DbSystemNameValues.POSTGRESQL;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemIncubatingValues.DERBY;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemIncubatingValues.HSQLDB;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.CLICKHOUSE;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.IBM_DB2;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.ORACLE_DB;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.SAP_HANA;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.SQLITE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.SqlQueryAnalyzer;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.instrumentation.jdbc.internal.dbinfo.DbInfo;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.sql.Statement;
import java.util.stream.Stream;
import org.h2.Driver;
import org.h2.tools.Server;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.sqlite.SQLiteErrorCode;
import org.sqlite.SQLiteException;

class JdbcAttributesGetterTest {

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static final JdbcAttributesGetter attributesGetter = new JdbcAttributesGetter();
  private static final String POLARDB = "polardb";

  private static Stream<String> identifierDialectDbSystemNames() {
    return Stream.of(POSTGRESQL, ORACLE_DB, IBM_DB2, DERBY, HSQLDB, SAP_HANA, CLICKHOUSE);
  }

  private static Stream<String> stringLiteralDialectDbSystemNames() {
    return Stream.of(
        // "A string is a sequence of bytes or characters, enclosed within either single quote
        // (') or double quote (") characters."
        // https://dev.mysql.com/doc/refman/8.0/en/string-literals.html
        MYSQL,
        // "When SET QUOTED_IDENTIFIER is OFF, ... Literals can be delimited by either single or
        // double quotation marks."
        // https://learn.microsoft.com/en-us/sql/t-sql/statements/set-quoted-identifier-transact-sql
        MICROSOFT_SQL_SERVER);
  }

  @ParameterizedTest
  @MethodSource("identifierDialectDbSystemNames")
  void getSqlDialectTreatsDoubleQuotesAsIdentifiers(String dbSystemName) {
    String query = "SELECT \"name\" FROM catalog";
    DbRequest request =
        DbRequest.create(DbInfo.builder().dbSystemName(dbSystemName).build(), query, false);

    assertThat(
            SqlQueryAnalyzer.create(true)
                .analyze(query, attributesGetter.getSqlDialect(request))
                .getQueryText())
        .isEqualTo(query);
  }

  @ParameterizedTest
  @MethodSource("stringLiteralDialectDbSystemNames")
  void getSqlDialectTreatsDoubleQuotesAsStringLiteralsByDefault(String dbSystemName) {
    String query = "SELECT \"name\" FROM catalog";
    DbRequest request =
        DbRequest.create(DbInfo.builder().dbSystemName(dbSystemName).build(), query, false);

    assertThat(
            SqlQueryAnalyzer.create(true)
                .analyze(query, attributesGetter.getSqlDialect(request))
                .getQueryText())
        .isEqualTo("SELECT ? FROM catalog");
  }

  @Test
  void getSqlDialectUsesPostgresqlDialectForPolardbJdbcUrl() {
    String query = "SELECT \"name\", 'sensitive' FROM catalog";
    DbInfo dbInfo = JdbcConnectionUrlParser.parse("jdbc:polardb://example.com/db", null);
    DbRequest request = DbRequest.create(dbInfo, query, false);

    assertThat(attributesGetter.getDbSystemName(request)).isEqualTo(POLARDB);
    assertThat(
            SqlQueryAnalyzer.create(true)
                .analyze(query, attributesGetter.getSqlDialect(request))
                .getQueryText())
        .isEqualTo("SELECT \"name\", ? FROM catalog");
  }

  @ParameterizedTest
  @MethodSource("errorCodes")
  void extractsPostgresqlCodes(
      int errorCode, String sqlState, String expectedErrorType, String expectedStatusCode) {
    DbRequest request =
        DbRequest.create(DbInfo.builder().dbSystemName(POSTGRESQL).build(), "SELECT 1", false);

    assertThat(
            attributesGetter.getErrorType(
                request, null, new SQLException("test", sqlState, errorCode)))
        .isEqualTo(expectedErrorType);
    assertThat(
            attributesGetter.getDbResponseStatusCode(
                request, null, new SQLException("test", sqlState, errorCode)))
        .isEqualTo(expectedStatusCode);
  }

  @ParameterizedTest
  @ValueSource(ints = {17008, 17009})
  void extractsOracleExceptionCodes(int errorCode) {
    DbRequest request =
        DbRequest.create(DbInfo.builder().dbSystemName(ORACLE_DB).build(), "SELECT 1", false);
    SQLException error = new SQLException("Closed locally", "99999", errorCode);

    assertThat(attributesGetter.getErrorType(request, null, error))
        .isEqualTo(Integer.toString(errorCode));
    assertThat(attributesGetter.getDbResponseStatusCode(request, null, error))
        .isEqualTo(Integer.toString(errorCode));
  }

  @ParameterizedTest
  @MethodSource("sqliteFallbackCodes")
  void extractsSqliteFallbackCodes(
      SQLException error, String expectedErrorType, String expectedStatusCode) {
    DbRequest request =
        DbRequest.create(DbInfo.builder().dbSystemName(SQLITE).build(), "SELECT 1", false);

    assertThat(attributesGetter.getErrorType(request, null, error)).isEqualTo(expectedErrorType);
    assertThat(attributesGetter.getDbResponseStatusCode(request, null, error))
        .isEqualTo(expectedStatusCode);
  }

  private static Stream<Arguments> sqliteFallbackCodes() {
    return Stream.of(
        argumentSet("primary code", new SQLException("test", "23000", 19), "19", "19"),
        argumentSet("SQLSTATE only", new SQLException("test", "23000", 0), "23000", "23000"),
        argumentSet(
            "masked unknown error", new SQLException("test", "23000", 255), "23000", "23000"),
        argumentSet(
            "Xerial unknown error",
            new SQLiteException("test", SQLiteErrorCode.UNKNOWN_ERROR),
            SQLiteException.class.getName(),
            null));
  }

  @ParameterizedTest
  @MethodSource("h2ApplicationErrorCodes")
  void preservesH2ApplicationErrorCodes(boolean tcp, int vendorCode, String expected)
      throws SQLException {
    String url = "jdbc:h2:mem:h2ApplicationErrors";
    Driver driver = new Driver();
    Connection connection = driver.connect(url, null);
    cleanup.deferCleanup(connection);
    try (Statement setup = connection.createStatement()) {
      setup.execute("CREATE ALIAS fail FOR \"" + H2Functions.class.getName() + ".fail\"");
    }

    if (tcp) {
      Server server = Server.createTcpServer("-tcpPort", "0").start();
      cleanup.deferCleanup(server::stop);
      url = "jdbc:h2:tcp://127.0.0.1:" + server.getPort() + "/mem:h2ApplicationErrors";
      connection = driver.connect(url, null);
      cleanup.deferCleanup(connection);
    }

    String query = "CALL fail(" + vendorCode + ")";
    try (Statement statement = connection.createStatement()) {
      SQLException error = catchThrowableOfType(SQLException.class, () -> statement.execute(query));
      DbRequest request = DbRequest.create(JdbcConnectionUrlParser.parse(url, null), query, false);

      assertThat(attributesGetter.getDbResponseStatusCode(request, null, error))
          .isEqualTo(expected);
      assertThat(attributesGetter.getErrorType(request, null, error)).isEqualTo(expected);
    }
  }

  private static Stream<Arguments> h2ApplicationErrorCodes() {
    return Stream.of(
        argumentSet("embedded alias with both codes", false, 42102, "42S02/42102"),
        argumentSet("embedded alias without a vendor code", false, 0, "42S02"),
        argumentSet("TCP alias with both codes", true, 42102, "42S02/42102"));
  }

  @Test
  void extractsNativeH2BatchCode() throws SQLException {
    String url = "jdbc:h2:mem:h2BatchError";
    String query = "INSERT INTO example VALUES (1)";
    try (Connection connection = new Driver().connect(url, null);
        Statement statement = connection.createStatement()) {
      statement.execute("CREATE TABLE example (id INTEGER PRIMARY KEY)");
      statement.addBatch(query);
      statement.addBatch(query);
      SQLException error = catchThrowableOfType(SQLException.class, statement::executeBatch);
      DbRequest request = DbRequest.create(JdbcConnectionUrlParser.parse(url, null), query, false);

      assertThat(attributesGetter.getDbResponseStatusCode(request, null, error)).isEqualTo("23505");
      assertThat(attributesGetter.getErrorType(request, null, error)).isEqualTo("23505");
    }
  }

  @ParameterizedTest
  @MethodSource("db2PlaceholderCodes")
  void extractsDb2PlaceholderCodes(
      String dbSystemName,
      String sqlState,
      int errorCode,
      String expectedStatusCode,
      String expectedErrorType) {
    DbRequest request =
        DbRequest.create(DbInfo.builder().dbSystemName(dbSystemName).build(), "SELECT 1", false);
    SQLException error = new SQLException("test", sqlState, errorCode);

    assertThat(attributesGetter.getDbResponseStatusCode(request, null, error))
        .isEqualTo(expectedStatusCode);
    assertThat(attributesGetter.getErrorType(request, null, error)).isEqualTo(expectedErrorType);
  }

  private static Stream<Arguments> db2PlaceholderCodes() {
    return Stream.of(
        argumentSet("Db2 placeholder with SQLSTATE", IBM_DB2, "08001", -99999, "08001", "08001"),
        argumentSet(
            "Db2 placeholder without SQLSTATE",
            IBM_DB2,
            null,
            -99999,
            null,
            SQLException.class.getName()),
        argumentSet("Db2 signed vendor code", IBM_DB2, "23505", -803, "-803", "-803"),
        argumentSet("Non-Db2 vendor code", MYSQL, "HY000", -99999, "-99999", "-99999"));
  }

  @ParameterizedTest
  @MethodSource("driverCodes")
  void extractsDriverSpecificCodes(String url, String sqlState, int errorCode, String expected) {
    DbInfo dbInfo = JdbcConnectionUrlParser.parse(url, null);
    DbRequest request = DbRequest.create(dbInfo, "SELECT 1", false);
    SQLException error = new SQLException("test", sqlState, errorCode);

    assertThat(attributesGetter.getDbResponseStatusCode(request, null, error)).isEqualTo(expected);
    assertThat(attributesGetter.getErrorType(request, null, error)).isEqualTo(expected);
  }

  private static Stream<Arguments> driverCodes() {
    return Stream.of(
        argumentSet(
            "Derby falls back to the network client code",
            "jdbc:derby://localhost/db",
            "",
            -4499,
            "-4499"),
        argumentSet(
            "ClickHouse prefers the native code",
            "jdbc:clickhouse://localhost/db",
            "22000",
            60,
            "60"),
        argumentSet(
            "ClickHouse falls back to SQLSTATE when the driver omits the native code",
            "jdbc:clickhouse://localhost/db",
            "22000",
            0,
            "22000"),
        argumentSet(
            "HyperSQL preserves SQLSTATE for the SIGNAL placeholder",
            "jdbc:hsqldb:mem:test",
            "45001",
            -1,
            "45001/-1"),
        argumentSet(
            "HyperSQL preserves SQLSTATE for the newer SIGNAL placeholder",
            "jdbc:hsqldb:mem:test",
            "45001",
            5800,
            "45001/5800"),
        argumentSet(
            "HyperSQL preserves the negative native code corresponding to the placeholder",
            "jdbc:hsqldb:mem:test",
            "45000",
            -5800,
            "-5800"),
        argumentSet(
            "HyperSQL preserves other positive native codes",
            "jdbc:hsqldb:mem:test",
            "42501",
            5501,
            "5501"),
        argumentSet(
            "HyperSQL preserves a signed native code",
            "jdbc:hsqldb:mem:test",
            "42501",
            -5501,
            "-5501"),
        argumentSet(
            "HyperSQL retains the code when SQLSTATE is missing",
            "jdbc:hsqldb:mem:test",
            null,
            -1,
            "-1"),
        argumentSet(
            "OceanBase in MySQL mode prefers the native code",
            "jdbc:oceanbase://localhost/db",
            "HY000",
            4012,
            "4012"));
  }

  @ParameterizedTest
  @MethodSource("timeoutCodes")
  void extractsSqlTimeoutCodes(
      String dbSystemName,
      int errorCode,
      String sqlState,
      String expectedErrorType,
      String expectedStatusCode) {
    DbRequest request =
        DbRequest.create(DbInfo.builder().dbSystemName(dbSystemName).build(), "SELECT 1", false);
    SQLTimeoutException error = new SQLTimeoutException("test", sqlState, errorCode);

    assertThat(attributesGetter.getErrorType(request, null, error)).isEqualTo(expectedErrorType);
    assertThat(attributesGetter.getDbResponseStatusCode(request, null, error))
        .isEqualTo(expectedStatusCode);
  }

  private static Stream<Arguments> timeoutCodes() {
    return Stream.of(
        argumentSet("Oracle vendor code", ORACLE_DB, 1013, "72000", "1013", "1013"),
        argumentSet("PostgreSQL SQLSTATE", POSTGRESQL, 0, "57014", "57014", "57014"),
        argumentSet("no code", MYSQL, 0, null, SQLTimeoutException.class.getName(), null));
  }

  @Test
  void omitsResponseStatusWithoutSqlException() {
    DbRequest request =
        DbRequest.create(DbInfo.builder().dbSystemName(POSTGRESQL).build(), "SELECT 1", false);

    assertThat(attributesGetter.getDbResponseStatusCode(request, null, null)).isNull();
    assertThat(attributesGetter.getDbResponseStatusCode(request, null, new IllegalStateException()))
        .isNull();
    assertThat(attributesGetter.getErrorType(request, null, null)).isNull();
    assertThat(attributesGetter.getErrorType(request, null, new IllegalStateException()))
        .isEqualTo(IllegalStateException.class.getName());
  }

  private static Stream<Arguments> errorCodes() {
    return Stream.of(
        argumentSet("PostgreSQL SQLSTATE takes precedence", 42, "42601", "42601", "42601"),
        argumentSet("negative vendor code", -42, null, "-42", "-42"),
        argumentSet("SQLSTATE with zero vendor code", 0, "42601", "42601", "42601"),
        argumentSet("null SQLSTATE is unavailable", 0, null, SQLException.class.getName(), null),
        argumentSet("empty SQLSTATE is unavailable", 0, "", SQLException.class.getName(), null),
        argumentSet(
            "successful completion SQLSTATE is available for status",
            42,
            "00000",
            SQLException.class.getName(),
            "00000"));
  }

  @Test
  void groupTargetReplacesHostAndOmitsPort() {
    DbInfo dbInfo =
        DbInfo.builder()
            .dbSystemName(MARIADB)
            .configuredServerTarget(ServerTarget.create("h1:15432,h2:15432", null))
            .build();
    DbRequest request = DbRequest.create(dbInfo, "SELECT 1", false);

    assertThat(attributesGetter.getServerAddress(request)).isEqualTo("h1:15432,h2:15432");
    assertThat(attributesGetter.getServerPort(request)).isNull();
  }

  @ParameterizedTest
  @MethodSource("incompleteMultiTargets")
  void incompleteMultiTargetOmitsHostAndPort(String url) {
    DbInfo dbInfo = JdbcConnectionUrlParser.parse(url, null);
    DbRequest request = DbRequest.create(dbInfo, "SELECT 1", false);

    assertThat(dbInfo.getConfiguredServerTarget()).isNull();
    assertThat(attributesGetter.getServerAddress(request)).isNull();
    assertThat(attributesGetter.getServerPort(request)).isNull();
  }

  private static Stream<Arguments> incompleteMultiTargets() {
    return Stream.of(
        argumentSet(
            "malformed PostgreSQL host list", "jdbc:postgresql://h1:5432,unexpected=value/db"),
        argumentSet("unsupported H2 host list", "jdbc:h2:tcp://h1:8082,h2:8083/db"),
        argumentSet("SQL Server failover without primary", "jdbc:sqlserver://;failoverPartner=h2"),
        argumentSet(
            "malformed SQL Server failover target",
            "jdbc:sqlserver://h1;failoverPartner=unexpected=value"),
        argumentSet(
            "malformed Oracle Easy Connect list",
            "jdbc:oracle:thin:@//h1,unexpected=value/service"),
        argumentSet(
            "malformed Oracle address list",
            "jdbc:oracle:thin:@(description=(address=(host=h1)(port=1521))"
                + "(address=(host=h2)(port=1522)"));
  }

  @Test
  void singularTargetKeepsHostAndPort() {
    DbInfo dbInfo =
        DbInfo.builder()
            .dbSystemName(MARIADB)
            .configuredServerTarget(ServerTarget.create("h1", 3306))
            .build();
    DbRequest request = DbRequest.create(dbInfo, "SELECT 1", false);

    assertThat(attributesGetter.getServerAddress(request)).isEqualTo("h1");
    assertThat(attributesGetter.getServerPort(request)).isEqualTo(3306);
  }

  public static final class H2Functions {
    public static int fail(int vendorCode) throws SQLException {
      throw new SQLException("Application error", "42S02", vendorCode);
    }

    private H2Functions() {}
  }
}
