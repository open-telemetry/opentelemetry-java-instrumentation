/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DB_RESPONSE_RETURNED_ROWS;

import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.sdk.testing.junit5.OpenTelemetryExtension;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junitpioneer.jupiter.SetSystemProperty;

@SetSystemProperty(
    key = "otel.instrumentation.jdbc.experimental.capture-response-returned-rows",
    value = "true")
class OpenTelemetryDriverReturnedRowsTest {

  @RegisterExtension
  static final OpenTelemetryExtension otelTesting = OpenTelemetryExtension.create();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @Test
  void systemProperty() throws SQLException {
    Driver h2Driver = new org.h2.Driver();
    OpenTelemetryDriver.addDriverCandidate(h2Driver);
    cleanup.deferCleanup(() -> OpenTelemetryDriver.removeDriverCandidate(h2Driver));
    OpenTelemetryDriver driver = new OpenTelemetryDriver();
    driver.setOpenTelemetry(otelTesting.getOpenTelemetry());
    Connection connection = driver.connect("jdbc:otel:h2:mem:", new Properties());
    cleanup.deferCleanup(connection);
    Statement statement = connection.createStatement();
    cleanup.deferCleanup(statement);

    ResultSet resultSet = statement.executeQuery("SELECT 1 UNION ALL SELECT 2");
    while (resultSet.next()) {}
    assertThat(otelTesting.getSpans()).isEmpty();
    resultSet.close();

    assertThat(otelTesting.getSpans())
        .singleElement()
        .satisfies(span -> assertThat(span).hasAttribute(DB_RESPONSE_RETURNED_ROWS, 2L));
  }
}
