/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_SUMMARY;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.DbAttributes.DB_STORED_PROCEDURE_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.HSQLDB;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import io.opentelemetry.instrumentation.jdbc.datasource.JdbcTelemetry;
import io.opentelemetry.instrumentation.jdbc.testing.AbstractJdbcInstrumentationTest;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import javax.sql.DataSource;
import org.hsqldb.jdbc.JDBCDriver;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JdbcInstrumentationTest extends AbstractJdbcInstrumentationTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  private static final JdbcTelemetry telemetry =
      JdbcTelemetry.builder(testing.getOpenTelemetry())
          .setDataSourceInstrumenterEnabled(true)
          .setTransactionInstrumenterEnabled(true)
          .build();

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected Connection wrap(Connection connection) throws SQLException {
    return ConnectionWrapper.wrap(connection, telemetry);
  }

  @Override
  protected DataSource wrap(DataSource dataSource) {
    return telemetry.instrument(dataSource);
  }

  @ParameterizedTest
  @ValueSource(strings = {"45001", "45002"})
  void signalPreservesSqlState(String sqlState) throws SQLException {
    // Later HyperSQL versions use a different code for SIGNAL.
    Assumptions.assumeFalse(testLatestDeps());
    try (Connection raw = new JDBCDriver().connect("jdbc:hsqldb:mem:signal" + sqlState, null)) {
      try (Statement setup = raw.createStatement()) {
        setup.execute(
            "CREATE PROCEDURE fail() MODIFIES SQL DATA SIGNAL SQLSTATE '" + sqlState + "'");
      }
      try (Connection connection = wrap(raw);
          Statement statement = connection.createStatement()) {
        SQLException error =
            catchThrowableOfType(SQLException.class, () -> statement.execute("CALL fail()"));

        assertThat((Throwable) error).isNotNull();
        assertThat(error.getSQLState()).isEqualTo(sqlState);
        assertThat(error.getErrorCode()).isEqualTo(-1);
        testing.waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, HSQLDB),
                    equalTo(DB_NAMESPACE, "signal" + sqlState),
                    equalTo(DB_QUERY_SUMMARY, "CALL fail"),
                    equalTo(DB_QUERY_TEXT, "CALL fail()"),
                    equalTo(DB_STORED_PROCEDURE_NAME, "fail"),
                    equalTo(DB_RESPONSE_STATUS_CODE, sqlState + "/-1"),
                    equalTo(ERROR_TYPE, sqlState + "/-1"))));
      }
    }
  }
}
