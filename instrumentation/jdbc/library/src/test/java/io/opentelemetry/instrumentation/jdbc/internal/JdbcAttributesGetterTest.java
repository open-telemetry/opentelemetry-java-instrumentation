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

import com.ibm.as400.access.AS400JDBCConnectionImpl;
import com.ibm.as400.access.AS400JDBCDatabaseMetaData;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.SqlQueryAnalyzer;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.instrumentation.jdbc.internal.dbinfo.DbInfo;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTimeoutException;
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

  @ParameterizedTest
  @MethodSource("toolboxPlaceholderCodes")
  void handlesToolboxPlaceholder(
      String url,
      Class<?> connectionOrMetadataType,
      SQLException error,
      String expectedStatusCode,
      String expectedErrorType) {
    DbInfo dbInfo = JdbcUtils.parseDbInfo(url, null, connectionOrMetadataType);
    DbRequest request = DbRequest.create(dbInfo, "SELECT 1", false);

    assertThat(attributesGetter.getDbResponseStatusCode(request, null, error))
        .isEqualTo(expectedStatusCode);
    assertThat(attributesGetter.getErrorType(request, null, error)).isEqualTo(expectedErrorType);
  }

  private static Stream<Arguments> toolboxPlaceholderCodes() {
    String toolboxUrl = "jdbc:as400://example.com/db";
    return Stream.of(
        argumentSet(
            "Toolbox placeholder falls back to SQLSTATE",
            toolboxUrl,
            AS400JDBCConnectionImpl.class,
            new SQLNonTransientConnectionException("Connection failed", "08001", -99999),
            "08001",
            "08001"),
        argumentSet(
            "Toolbox placeholder without SQLSTATE is omitted",
            "jdbc:as400://example.com",
            AS400JDBCDatabaseMetaData.class,
            new SQLException("Connection failed", null, -99999),
            null,
            SQLException.class.getName()),
        argumentSet(
            "Toolbox signed server code still takes precedence",
            toolboxUrl,
            AS400JDBCConnectionImpl.class,
            new SQLIntegrityConstraintViolationException("Duplicate key", "23505", -803),
            "-803",
            "-803"),
        argumentSet(
            "Toolbox URL with a native Db2 connection retains the vendor code",
            toolboxUrl,
            Connection.class,
            new SQLException("Connection failed", "08001", -99999),
            "-99999",
            "-99999"),
        argumentSet(
            "Generic JDBC URL retains both codes",
            "jdbc:custom://example.com/db",
            Connection.class,
            new SQLException("Connection failed", "08001", -99999),
            "08001/-99999",
            "08001/-99999"));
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
}
