/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.r2dbc.v1_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.SqlQueryAnalyzer;
import io.opentelemetry.instrumentation.r2dbc.v1_0.internal.DbExecution;
import io.opentelemetry.instrumentation.r2dbc.v1_0.internal.R2dbcSqlAttributesGetter;
import io.r2dbc.proxy.core.QueryExecutionInfo;
import io.r2dbc.proxy.core.QueryInfo;
import io.r2dbc.proxy.test.MockConnectionInfo;
import io.r2dbc.proxy.test.MockQueryExecutionInfo;
import io.r2dbc.spi.ConnectionFactoryOptions;
import io.r2dbc.spi.R2dbcBadGrammarException;
import io.r2dbc.spi.R2dbcException;
import io.r2dbc.spi.R2dbcTimeoutException;
import java.util.Collection;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

class R2dbcSqlAttributesGetterTest {

  private final R2dbcSqlAttributesGetter getter = new R2dbcSqlAttributesGetter();

  @ParameterizedTest
  @MethodSource("responseStatuses")
  void responseStatus(
      String dbSystemName, Throwable error, String expectedErrorType, String expectedStatus) {
    DbExecution request = request(dbSystemName);

    assertThat(getter.getDbResponseStatusCode(request, null, error)).isEqualTo(expectedStatus);
    assertThat(getter.getErrorType(request, null, error)).isEqualTo(expectedErrorType);
  }

  private static Stream<Arguments> responseStatuses() {
    return Stream.of(
        argumentSet(
            "SQLSTATE takes precedence for PostgreSQL",
            "postgresql",
            new R2dbcBadGrammarException("test", "42601", 42),
            "42601",
            "42601"),
        argumentSet(
            "vendor code takes precedence for MySQL",
            "mysql",
            new R2dbcBadGrammarException("test", "42000", 1064),
            "1064",
            "1064"),
        argumentSet(
            "ordinary SPI exception exposes SQLSTATE",
            "postgresql",
            new R2dbcException("test", "08006", 0) {},
            "08006",
            "08006"),
        argumentSet(
            "no SQLSTATE",
            "postgresql",
            new R2dbcBadGrammarException("test"),
            R2dbcBadGrammarException.class.getName(),
            null),
        argumentSet(
            "non-database failure",
            "postgresql",
            new IllegalStateException("test"),
            IllegalStateException.class.getName(),
            null),
        argumentSet(
            "success SQLSTATE",
            "postgresql",
            new R2dbcBadGrammarException("test", "00000", 42),
            R2dbcBadGrammarException.class.getName(),
            "00000"));
  }

  @ParameterizedTest
  @MethodSource("timeoutCodes")
  void extractsR2dbcTimeoutCodes(
      String dbSystemName,
      int errorCode,
      String sqlState,
      String expectedErrorType,
      String expectedStatusCode) {
    DbExecution request = request(dbSystemName);
    R2dbcTimeoutException error = new TestR2dbcTimeoutException(sqlState, errorCode);

    assertThat(getter.getErrorType(request, null, error)).isEqualTo(expectedErrorType);
    assertThat(getter.getDbResponseStatusCode(request, null, error)).isEqualTo(expectedStatusCode);
  }

  private static Stream<Arguments> timeoutCodes() {
    return Stream.of(
        argumentSet("MySQL vendor code", "mysql", 1064, "HYT00", "1064", "1064"),
        argumentSet("PostgreSQL SQLSTATE", "postgresql", 0, "HYT00", "HYT00", "HYT00"),
        argumentSet(
            "zero vendor code and no SQLSTATE",
            "mysql",
            0,
            null,
            TestR2dbcTimeoutException.class.getName(),
            null),
        argumentSet(
            "successful completion SQLSTATE is available for status",
            "postgresql",
            0,
            "00000",
            TestR2dbcTimeoutException.class.getName(),
            "00000"));
  }

  @Test
  void rawQueryTextsForSingleQuery() {
    QueryExecutionInfo queryExecutionInfo =
        MockQueryExecutionInfo.builder()
            .queryInfo(new QueryInfo("INSERT INTO person VALUES(1)"))
            .connectionInfo(MockConnectionInfo.builder().build())
            .build();
    ConnectionFactoryOptions factoryOptions =
        ConnectionFactoryOptions.parse("r2dbc:postgresql://localhost/db");
    DbExecution dbExecution = new DbExecution(queryExecutionInfo, factoryOptions);

    Collection<String> rawQueryTexts = getter.getRawQueryTexts(dbExecution);

    assertThat(rawQueryTexts).isSameAs(dbExecution.getRawQueryTexts());
    assertThat(rawQueryTexts).containsExactly("INSERT INTO person VALUES(1)");
  }

  @Test
  void rawQueryTextsForBatch() {
    QueryExecutionInfo queryExecutionInfo =
        MockQueryExecutionInfo.builder()
            .queryInfo(new QueryInfo("INSERT INTO person VALUES(1)"))
            .queryInfo(new QueryInfo("INSERT INTO person VALUES(2)"))
            .batchSize(2)
            .connectionInfo(MockConnectionInfo.builder().build())
            .build();
    ConnectionFactoryOptions factoryOptions =
        ConnectionFactoryOptions.parse("r2dbc:postgresql://localhost/db");
    DbExecution dbExecution = new DbExecution(queryExecutionInfo, factoryOptions);

    Collection<String> rawQueryTexts = getter.getRawQueryTexts(dbExecution);

    assertThat(rawQueryTexts).isSameAs(dbExecution.getRawQueryTexts());
    assertThat(rawQueryTexts)
        .containsExactly("INSERT INTO person VALUES(1)", "INSERT INTO person VALUES(2)");
    assertThat(getter.getDbOperationBatchSize(dbExecution)).isEqualTo(2);
  }

  @ParameterizedTest
  @MethodSource("dialects")
  void sqlDialect(String connectionFactoryUrl, String expectedQueryText) {
    String query = "SELECT * FROM \"customers\"";
    QueryExecutionInfo queryExecutionInfo =
        MockQueryExecutionInfo.builder()
            .queryInfo(new QueryInfo(query))
            .connectionInfo(MockConnectionInfo.builder().build())
            .build();
    DbExecution dbExecution =
        new DbExecution(queryExecutionInfo, ConnectionFactoryOptions.parse(connectionFactoryUrl));

    assertThat(
            SqlQueryAnalyzer.create(true)
                .analyze(query, getter.getSqlDialect(dbExecution))
                .getQueryText())
        .isEqualTo(expectedQueryText);
  }

  private static Stream<Arguments> dialects() {
    return Stream.of(
        argumentSet("PostgreSQL", "r2dbc:postgresql://localhost/db", "SELECT * FROM \"customers\""),
        argumentSet("Oracle", "r2dbc:oracle://localhost/db", "SELECT * FROM \"customers\""),
        argumentSet("DB2", "r2dbc:db2://localhost/db", "SELECT * FROM \"customers\""),
        argumentSet("ClickHouse", "r2dbc:clickhouse://localhost/db", "SELECT * FROM \"customers\""),
        argumentSet("MySQL", "r2dbc:mysql://localhost/db", "SELECT * FROM ?"),
        argumentSet("SQL Server", "r2dbc:mssql://localhost/db", "SELECT * FROM ?"),
        argumentSet("unknown", "r2dbc:unknown://localhost/db", "SELECT * FROM ?"));
  }

  @Test
  void multiHostUrlKeepsAddressAndHasNoPort() {
    DbExecution dbExecution =
        new DbExecution(
            queryExecutionInfo(),
            ConnectionFactoryOptions.parse("r2dbc:mariadb:sequential://host1:3306,host2:3307/db"));

    assertThat(getter.getServerAddress(dbExecution)).isEqualTo("host1:3306,host2:3307");
    assertThat(getter.getServerPort(dbExecution)).isNull();
  }

  @Test
  void multiHostOptionsOmitTheKnownDefaultPort() {
    DbExecution dbExecution =
        new DbExecution(
            queryExecutionInfo(),
            ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "mariadb")
                .option(ConnectionFactoryOptions.HOST, "host1,host2")
                .option(ConnectionFactoryOptions.PORT, 3306)
                .build());

    assertThat(getter.getServerAddress(dbExecution)).isEqualTo("host1,host2");
    assertThat(getter.getServerPort(dbExecution)).isEqualTo(null);
  }

  @Test
  void multiHostOptionsInlineASharedNonDefaultPort() {
    DbExecution dbExecution =
        new DbExecution(
            queryExecutionInfo(),
            ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "mariadb")
                .option(ConnectionFactoryOptions.HOST, "host1,host2")
                .option(ConnectionFactoryOptions.PORT, 3307)
                .build());

    assertThat(getter.getServerAddress(dbExecution)).isEqualTo("host1:3307,host2:3307");
    assertThat(getter.getServerPort(dbExecution)).isEqualTo(null);
  }

  @Test
  void multiHostOptionsRemoveUserInfoFromTheConfiguredTarget() {
    DbExecution dbExecution =
        new DbExecution(
            queryExecutionInfo(),
            ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "postgresql")
                .option(ConnectionFactoryOptions.HOST, "user:secret@host1,host2")
                .build());

    assertThat(getter.getServerAddress(dbExecution)).isEqualTo("host1,host2");
  }

  @Test
  void malformedMultiHostOptionsOmitTheConfiguredTarget() {
    DbExecution dbExecution =
        new DbExecution(
            queryExecutionInfo(),
            ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "postgresql")
                .option(ConnectionFactoryOptions.HOST, "host1:invalid,host2")
                .build());

    assertThat(getter.getServerAddress(dbExecution)).isEqualTo(null);
  }

  @ParameterizedTest
  @ValueSource(strings = {"[host1]:5432", "[host1]:5432,host2"})
  void bracketedNonIpv6OptionsOmitTheConfiguredTarget(String host) {
    DbExecution dbExecution =
        new DbExecution(
            queryExecutionInfo(),
            ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "postgresql")
                .option(ConnectionFactoryOptions.HOST, host)
                .build());

    assertThat(getter.getServerAddress(dbExecution)).isEqualTo(null);
    assertThat(getter.getServerPort(dbExecution)).isNull();
  }

  @Test
  void singleHostOptionsRemoveUserInfoFromTheConfiguredTarget() {
    DbExecution dbExecution =
        new DbExecution(
            queryExecutionInfo(),
            ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "postgresql")
                .option(ConnectionFactoryOptions.HOST, "user:secret@host1")
                .option(ConnectionFactoryOptions.PORT, 5432)
                .build());

    assertThat(getter.getServerAddress(dbExecution)).isEqualTo("host1");
    assertThat(getter.getServerPort(dbExecution)).isEqualTo(null);
  }

  @Test
  void malformedSingleHostOptionsOmitTheConfiguredTarget() {
    DbExecution dbExecution =
        new DbExecution(
            queryExecutionInfo(),
            ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "postgresql")
                .option(ConnectionFactoryOptions.HOST, "host1:invalid")
                .option(ConnectionFactoryOptions.PORT, 5432)
                .build());

    assertThat(getter.getServerAddress(dbExecution)).isEqualTo(null);
    assertThat(getter.getServerPort(dbExecution)).isEqualTo(null);
  }

  @Test
  void singleHostOmitsKnownDefaultPort() {
    DbExecution dbExecution =
        new DbExecution(
            queryExecutionInfo(),
            ConnectionFactoryOptions.parse("r2dbc:postgresql://host1:5432/db"));

    assertThat(getter.getServerAddress(dbExecution)).isEqualTo("host1");
    assertThat(getter.getServerPort(dbExecution)).isEqualTo(null);
  }

  @Test
  void unixDomainSocketOmitsPortFromConfiguredTarget() {
    DbExecution dbExecution =
        new DbExecution(
            queryExecutionInfo(),
            ConnectionFactoryOptions.builder()
                .option(ConnectionFactoryOptions.DRIVER, "postgresql")
                .option(ConnectionFactoryOptions.HOST, "/var/run/postgresql/.s.PGSQL.5432")
                .option(ConnectionFactoryOptions.PORT, 5432)
                .build());

    assertThat(getter.getServerAddress(dbExecution)).isEqualTo("/var/run/postgresql/.s.PGSQL.5432");
    assertThat(getter.getServerPort(dbExecution)).isEqualTo(null);
  }

  private static QueryExecutionInfo queryExecutionInfo() {
    return MockQueryExecutionInfo.builder()
        .queryInfo(new QueryInfo("SELECT 1"))
        .connectionInfo(MockConnectionInfo.builder().build())
        .build();
  }

  private static DbExecution request(String dbSystemName) {
    return new DbExecution(
        queryExecutionInfo(),
        ConnectionFactoryOptions.parse("r2dbc:" + dbSystemName + "://localhost/db"));
  }

  private static final class TestR2dbcTimeoutException extends R2dbcTimeoutException {

    private static final long serialVersionUID = 1L;

    TestR2dbcTimeoutException(String sqlState, int errorCode) {
      super("test", "SELECT 1", errorCode, sqlState);
    }
  }
}
