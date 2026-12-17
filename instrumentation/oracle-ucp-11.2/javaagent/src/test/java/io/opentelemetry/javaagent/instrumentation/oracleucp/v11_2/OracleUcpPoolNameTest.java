/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.oracleucp.v11_2;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DB_CLIENT_CONNECTION_POOL_NAME;
import static java.util.stream.Collectors.toSet;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.db.DbConnectionPoolMetricsAssertions;
import io.opentelemetry.instrumentation.testing.junit.db.MockDriver;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import java.util.ArrayList;
import java.util.List;
import oracle.jdbc.pool.OracleDataSource;
import oracle.ucp.UniversalConnectionPool;
import oracle.ucp.jdbc.PoolDataSource;
import oracle.ucp.jdbc.PoolDataSourceFactory;
import oracle.ucp.jdbc.PoolDataSourceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OracleUcpPoolNameTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.oracle-ucp-11.2";
  private static final String CONNECTION_USAGE_METRIC_NAME = "db.client.connection.count";

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void shouldDerivePoolNameFromOracleJdbcUrl() throws Exception {
    PoolDataSource connectionPool = createPool("jdbc:oracle:thin:@//db.example:1522/orders");
    UniversalConnectionPool universalConnectionPool = startPool(connectionPool);

    try {
      assertPoolMetricsWithDatabaseAttributes("orders");
      assertThat(connectionPool.getConnectionPoolName()).isNotEqualTo("orders");
    } finally {
      universalConnectionPool.stop();
    }

    assertNoConnectionPoolMetrics();
  }

  @Test
  void shouldUseExplicitPoolNameWithDatabaseAttributes() throws Exception {
    PoolDataSource connectionPool = createPool("jdbc:oracle:thin:@//db.example:1522/orders");
    connectionPool.setConnectionPoolName("explicitPool");
    UniversalConnectionPool universalConnectionPool = startPool(connectionPool);

    try {
      assertPoolMetricsWithDatabaseAttributes("explicitPool");
    } finally {
      universalConnectionPool.stop();
    }

    assertNoConnectionPoolMetrics();
  }

  @Test
  void shouldUseFallbackWhenJdbcInformationIsMissing() throws Exception {
    PoolDataSource connectionPool = createPool("jdbc:oracle:oci8:@");
    UniversalConnectionPool universalConnectionPool = startPool(connectionPool);

    try {
      assertPoolMetrics("oracle.db");
    } finally {
      universalConnectionPool.stop();
    }

    assertNoConnectionPoolMetrics();
  }

  @Test
  void shouldDerivePoolNameFromConnectionProperties() throws Exception {
    PoolDataSource connectionPool = createPool("jdbc:oracle:oci8:@");
    connectionPool.setConnectionProperty("serverName", "properties.example");
    connectionPool.setConnectionProperty("portNumber", "1523");
    connectionPool.setConnectionProperty("databaseName", "inventory");
    UniversalConnectionPool universalConnectionPool = startPool(connectionPool);

    try {
      assertPoolMetrics("inventory");
    } finally {
      universalConnectionPool.stop();
    }

    assertNoConnectionPoolMetrics();
  }

  @Test
  void shouldDerivePoolNameFromConnectionPropertiesWithoutJdbcUrl() throws Exception {
    assumeFalse(testLatestDeps(), "UCP latest requires a JDBC URL");

    PoolDataSource connectionPool = createPoolWithoutJdbcUrl(TestOracleDataSource.class);
    connectionPool.setConnectionProperty("serverName", "properties.example");
    connectionPool.setConnectionProperty("portNumber", "5432");
    connectionPool.setConnectionProperty("databaseName", "inventory");
    UniversalConnectionPool universalConnectionPool = startPool(connectionPool);

    try {
      poolMetricsAssertions("inventory")
          .withDatabaseAttributes(
              equalTo(DB_NAMESPACE, "inventory"),
              equalTo(SERVER_ADDRESS, "properties.example"),
              equalTo(SERVER_PORT, 5432))
          .assertConnectionPoolEmitsMetrics();
    } finally {
      universalConnectionPool.stop();
    }

    assertNoConnectionPoolMetrics();
  }

  @ParameterizedTest
  @CsvSource({"1521, ", "1522, 1522"})
  void shouldUsePoolDataSourcePropertiesForMetricsWithoutJdbcUrl(
      int configuredPort, Long expectedPort) throws Exception {
    assumeFalse(testLatestDeps(), "UCP latest requires a JDBC URL");

    PoolDataSource connectionPool = createPoolWithoutJdbcUrl(OracleDataSource.class);
    connectionPool.setConnectionProperty("serverName", "properties.example");
    connectionPool.setConnectionProperty("portNumber", "1523");
    connectionPool.setConnectionProperty("databaseName", "inventory");
    connectionPool.setServerName("setters.example");
    connectionPool.setPortNumber(configuredPort);
    connectionPool.setDatabaseName("billing");
    UniversalConnectionPool universalConnectionPool = startPool(connectionPool);

    try {
      List<AttributeAssertion> attributes = new ArrayList<>();
      attributes.add(equalTo(DB_SYSTEM_NAME, "oracle.db"));
      attributes.add(equalTo(DB_NAMESPACE, "billing"));
      attributes.add(equalTo(SERVER_ADDRESS, "setters.example"));
      if (expectedPort != null) {
        attributes.add(equalTo(SERVER_PORT, expectedPort));
      }
      poolMetricsAssertions("billing")
          .withDatabaseAttributes(attributes.toArray(new AttributeAssertion[0]))
          .assertConnectionPoolEmitsMetrics();
    } finally {
      universalConnectionPool.stop();
    }

    assertNoConnectionPoolMetrics();
  }

  @Test
  void shouldRetainDerivedPoolNameAfterRestart() throws Exception {
    PoolDataSource connectionPool = createPool("jdbc:oracle:thin:@//db.example:1522/orders");
    UniversalConnectionPool universalConnectionPool = startPool(connectionPool);

    try {
      assertPoolMetricsWithDatabaseAttributes("orders");

      universalConnectionPool.stop();
      testing.clearData();
      universalConnectionPool.start();

      assertPoolMetricsWithDatabaseAttributes("orders");
    } finally {
      universalConnectionPool.stop();
    }

    assertNoConnectionPoolMetrics();
  }

  @Test
  void shouldUseExplicitPoolNameAfterRename() throws Exception {
    PoolDataSource connectionPool = createPool("jdbc:oracle:thin:@//db.example:1522/orders");
    UniversalConnectionPool universalConnectionPool = startPool(connectionPool);

    try {
      assertPoolMetricsWithDatabaseAttributes("orders");

      universalConnectionPool.stop();
      testing.clearData();
      universalConnectionPool.setName("renamedPool");
      universalConnectionPool.start();

      assertPoolMetricsWithDatabaseAttributes("renamedPool");
    } finally {
      universalConnectionPool.stop();
    }

    assertNoConnectionPoolMetrics();
  }

  @Test
  void shouldMergeDuplicateDerivedPoolNamesWithoutChangingUcpNames() throws Exception {
    PoolDataSource firstPool = createPool("jdbc:oracle:thin:@//db.example:1522/orders");
    PoolDataSource secondPool = createPool("jdbc:oracle:thin:@//db.example:1522/orders");

    UniversalConnectionPool firstConnectionPool = startPool(firstPool);
    UniversalConnectionPool secondConnectionPool = startPool(secondPool);

    try {
      assertThat(firstPool.getConnectionPoolName())
          .isNotEqualTo(secondPool.getConnectionPoolName());
      assertConnectionUsagePoolNames("orders");
    } finally {
      firstConnectionPool.stop();
      secondConnectionPool.stop();
    }

    assertNoConnectionPoolMetrics();
  }

  private static PoolDataSource createPoolWithoutJdbcUrl(
      Class<? extends OracleDataSource> connectionFactory) throws Exception {
    PoolDataSource connectionPool = PoolDataSourceFactory.getPoolDataSource();
    connectionPool.setConnectionFactoryClassName(connectionFactory.getName());
    connectionPool.setInitialPoolSize(0);
    connectionPool.setMinPoolSize(0);
    return connectionPool;
  }

  private static PoolDataSource createPool(String jdbcUrl) throws Exception {
    PoolDataSource connectionPool = PoolDataSourceFactory.getPoolDataSource();
    connectionPool.setConnectionFactoryClassName(MockDriver.class.getName());
    connectionPool.setURL(jdbcUrl);
    return connectionPool;
  }

  private static UniversalConnectionPool startPool(PoolDataSource connectionPool) throws Exception {
    UniversalConnectionPool universalConnectionPool =
        ((PoolDataSourceImpl) connectionPool).createUniversalConnectionPool();
    universalConnectionPool.start();
    return universalConnectionPool;
  }

  private static void assertPoolMetrics(String poolName) {
    poolMetricsAssertions(poolName).assertConnectionPoolEmitsMetrics();
  }

  private static void assertPoolMetricsWithDatabaseAttributes(String poolName) {
    poolMetricsAssertions(poolName)
        .withDatabaseAttributes(
            equalTo(DB_SYSTEM_NAME, "oracle.db"),
            equalTo(DB_NAMESPACE, "orders"),
            equalTo(SERVER_ADDRESS, "db.example"),
            equalTo(SERVER_PORT, 1522))
        .assertConnectionPoolEmitsMetrics();
  }

  private static DbConnectionPoolMetricsAssertions poolMetricsAssertions(String poolName) {
    return DbConnectionPoolMetricsAssertions.create(testing, INSTRUMENTATION_NAME, poolName)
        .disableMinIdleConnections()
        .disableMaxIdleConnections()
        .disableConnectionTimeouts()
        .disableCreateTime()
        .disableWaitTime()
        .disableUseTime();
  }

  private static void assertConnectionUsagePoolNames(String... poolNames) {
    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        CONNECTION_USAGE_METRIC_NAME,
        metrics ->
            metrics.anySatisfy(metric ->
                assertThat(
                        metric.getLongSumData().getPoints().stream()
                            .map(point -> point.getAttributes().get(DB_CLIENT_CONNECTION_POOL_NAME))
                            .collect(toSet()))
                    .containsExactlyInAnyOrder(poolNames)));
  }

  private static void assertNoConnectionPoolMetrics() {
    testing.clearData();

    await()
        .untilAsserted(() ->
            assertThat(testing.metrics())
                .filteredOn(metric ->
                    metric.getInstrumentationScopeInfo().getName().equals(INSTRUMENTATION_NAME))
                .isEmpty());
  }
}
