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
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.SqlQueryAnalyzer;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.instrumentation.jdbc.internal.dbinfo.DbInfo;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTimeoutException;
import java.sql.SQLTransientConnectionException;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class JdbcAttributesGetterTest {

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

  @Test
  void prefersSqlTimeoutExceptionOverDatabaseCodes() {
    DbRequest request =
        DbRequest.create(DbInfo.builder().dbSystemName(MYSQL).build(), "SELECT 1", false);
    SQLTimeoutException error = new TestSqlTimeoutException("test", "HYT00", 1064);

    assertThat(attributesGetter.getErrorType(request, null, error))
        .isEqualTo(TestSqlTimeoutException.class.getName());
    assertThat(attributesGetter.getDbResponseStatusCode(request, null, error)).isEqualTo("1064");
  }

  @ParameterizedTest
  @MethodSource("connectionErrors")
  void prefersTypedConnectionExceptionsOverDatabaseCodes(
      String dbSystemName, SQLException error, String expectedStatusCode) {
    DbRequest request =
        DbRequest.create(DbInfo.builder().dbSystemName(dbSystemName).build(), "SELECT 1", false);

    assertThat(attributesGetter.getErrorType(request, null, error))
        .isEqualTo(error.getClass().getName());
    assertThat(attributesGetter.getDbResponseStatusCode(request, null, error))
        .isEqualTo(expectedStatusCode);
  }

  private static Stream<Arguments> connectionErrors() {
    return Stream.of(
        Arguments.of(POSTGRESQL, new SQLNonTransientConnectionException("test", "08006"), "08006"),
        Arguments.of(POSTGRESQL, new SQLTransientConnectionException("test", "08006"), "08006"),
        Arguments.of(POSTGRESQL, new SQLNonTransientConnectionException("test", "08001"), "08001"),
        Arguments.of(POSTGRESQL, new SQLTransientConnectionException("test", "08001"), "08001"),
        Arguments.of(MYSQL, new SQLNonTransientConnectionException("test", "08001", 1042), "1042"),
        Arguments.of(MYSQL, new SQLTransientConnectionException("test", "08001", 1042), "1042"));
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

  private static final class TestSqlTimeoutException extends SQLTimeoutException {

    private static final long serialVersionUID = 1L;

    TestSqlTimeoutException(String reason, String sqlState, int vendorCode) {
      super(reason, sqlState, vendorCode);
    }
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
}
