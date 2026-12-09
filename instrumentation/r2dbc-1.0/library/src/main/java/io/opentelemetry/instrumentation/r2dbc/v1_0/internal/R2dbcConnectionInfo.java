/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.r2dbc.v1_0.internal;

import static io.r2dbc.spi.ConnectionFactoryOptions.DATABASE;
import static io.r2dbc.spi.ConnectionFactoryOptions.DRIVER;
import static io.r2dbc.spi.ConnectionFactoryOptions.HOST;
import static io.r2dbc.spi.ConnectionFactoryOptions.PORT;
import static io.r2dbc.spi.ConnectionFactoryOptions.PROTOCOL;
import static io.r2dbc.spi.ConnectionFactoryOptions.SSL;
import static io.r2dbc.spi.ConnectionFactoryOptions.USER;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.DbServerTarget;
import io.r2dbc.spi.ConnectionFactoryOptions;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;

final class R2dbcConnectionInfo {
  // copied from DbAttributes.DbSystemNameValues
  private static final String POSTGRESQL = "postgresql";
  // copied from DbAttributes.DbSystemNameValues
  private static final String MYSQL = "mysql";
  // copied from DbAttributes.DbSystemNameValues
  private static final String MARIADB = "mariadb";
  // copied from DbAttributes.DbSystemNameValues
  private static final String MICROSOFT_SQL_SERVER = "microsoft.sql_server";
  // copied from DbIncubatingAttributes.DbSystemNameIncubatingValues
  private static final String ORACLE_DB = "oracle.db";
  // copied from DbIncubatingAttributes.DbSystemNameIncubatingValues
  private static final String IBM_DB2 = "ibm.db2";
  // copied from DbIncubatingAttributes.DbSystemNameIncubatingValues
  private static final String CLICKHOUSE = "clickhouse";
  // copied from DbIncubatingAttributes.DbSystemNameIncubatingValues
  private static final String H2DATABASE = "h2database";
  // copied from DbIncubatingAttributes.DbSystemNameIncubatingValues
  private static final String OTHER_SQL = "other_sql";
  // copied from DbIncubatingAttributes.DbSystemIncubatingValues
  private static final String MSSQL = "mssql";
  // copied from DbIncubatingAttributes.DbSystemIncubatingValues
  private static final String ORACLE = "oracle";
  // copied from DbIncubatingAttributes.DbSystemIncubatingValues
  private static final String DB2 = "db2";
  // copied from DbIncubatingAttributes.DbSystemIncubatingValues
  private static final String H2 = "h2";

  // R2DBC driver identifier -> stable semconv db.system.name value
  private static final Map<String, String> DRIVER_TO_SYSTEM_NAME = buildDriverToSystemName();
  // stable semconv db.system.name value -> old semconv db.system value, where the two differ
  private static final Map<String, String> SYSTEM_NAME_TO_SYSTEM = buildSystemNameToSystem();
  private static final Map<String, Integer> DRIVER_TO_DEFAULT_PORT = buildDriverToDefaultPort();

  private final String systemName;
  private final String system;
  @Nullable private final String user;
  @Nullable private final String namespace;
  @Nullable private final String serverAddress;
  @Nullable private final Integer serverPort;
  @Nullable private final DbServerTarget configuredServerTarget;
  private final String connectionString;

  R2dbcConnectionInfo(ConnectionFactoryOptions factoryOptions) {
    String driver =
        factoryOptions.hasOption(DRIVER) ? (String) factoryOptions.getValue(DRIVER) : null;
    String protocol =
        factoryOptions.hasOption(PROTOCOL) ? (String) factoryOptions.getValue(PROTOCOL) : null;
    String resolvedDriver = resolveDriver(driver, protocol);
    String resolvedProtocol = resolveProtocol(driver, protocol);
    this.systemName = resolveDbSystemName(resolvedDriver);
    this.system = resolveDbSystem(this.systemName);
    this.user = factoryOptions.hasOption(USER) ? (String) factoryOptions.getValue(USER) : null;
    this.namespace =
        factoryOptions.hasOption(DATABASE) ? (String) factoryOptions.getValue(DATABASE) : null;
    this.serverAddress =
        factoryOptions.hasOption(HOST) ? (String) factoryOptions.getValue(HOST) : null;
    this.serverPort =
        factoryOptions.hasOption(PORT) ? (Integer) factoryOptions.getValue(PORT) : null;
    Integer defaultPort =
        resolveDefaultPort(resolvedDriver, resolvedProtocol, isSslEnabled(factoryOptions));
    this.configuredServerTarget = R2dbcServerTarget.create(serverAddress, serverPort, defaultPort);
    this.connectionString =
        String.format(
            "%s%s:%s%s",
            driver != null ? driver : "",
            protocol != null ? ":" + protocol : "",
            serverAddress != null ? "//" + serverAddress : "",
            serverPort != null ? ":" + serverPort : "");
  }

  String getSystemName() {
    return systemName;
  }

  @Deprecated // to be removed in 3.0
  String getSystem() {
    return system;
  }

  @Nullable
  String getUser() {
    return user;
  }

  @Nullable
  String getNamespace() {
    return namespace;
  }

  @Nullable
  String getServerAddress() {
    return serverAddress;
  }

  @Nullable
  Integer getServerPort() {
    return serverPort;
  }

  @Nullable
  DbServerTarget getConfiguredServerTarget() {
    return configuredServerTarget;
  }

  String getConnectionString() {
    return connectionString;
  }

  private static Map<String, String> buildDriverToSystemName() {
    Map<String, String> map = new HashMap<>();
    map.put(POSTGRESQL, POSTGRESQL);
    map.put(MYSQL, MYSQL);
    map.put(MARIADB, MARIADB);
    map.put(MSSQL, MICROSOFT_SQL_SERVER);
    map.put(ORACLE, ORACLE_DB);
    map.put(DB2, IBM_DB2);
    map.put(CLICKHOUSE, CLICKHOUSE);
    map.put(H2, H2DATABASE);
    return map;
  }

  private static Map<String, String> buildSystemNameToSystem() {
    Map<String, String> map = new HashMap<>();
    map.put(MICROSOFT_SQL_SERVER, MSSQL);
    map.put(ORACLE_DB, ORACLE);
    map.put(IBM_DB2, DB2);
    map.put(H2DATABASE, H2);
    return map;
  }

  private static Map<String, Integer> buildDriverToDefaultPort() {
    Map<String, Integer> map = new HashMap<>();
    map.put(POSTGRESQL, 5432);
    map.put(MYSQL, 3306);
    map.put(MARIADB, 3306);
    map.put(MSSQL, 1433);
    map.put(ORACLE, 1521);
    map.put(DB2, 50000);
    return map;
  }

  @Nullable
  private static String resolveDriver(@Nullable String driver, @Nullable String protocol) {
    if (!"pool".equals(driver) || protocol == null) {
      return driver;
    }
    int separator = protocol.indexOf(':');
    return separator < 0 ? protocol : protocol.substring(0, separator);
  }

  @Nullable
  private static String resolveProtocol(@Nullable String driver, @Nullable String protocol) {
    if (!"pool".equals(driver) || protocol == null) {
      return protocol;
    }
    int separator = protocol.indexOf(':');
    return separator < 0 ? null : protocol.substring(separator + 1);
  }

  private static boolean isSslEnabled(ConnectionFactoryOptions factoryOptions) {
    Object ssl = factoryOptions.hasOption(SSL) ? factoryOptions.getValue(SSL) : null;
    // a connection url query parameter keeps its string form, while the r2dbcs scheme and the
    // programmatic option carry a boolean
    return Boolean.TRUE.equals(ssl)
        || (ssl instanceof String && Boolean.parseBoolean((String) ssl));
  }

  @Nullable
  private static Integer resolveDefaultPort(
      @Nullable String driver, @Nullable String protocol, boolean ssl) {
    if (CLICKHOUSE.equals(driver)) {
      return resolveClickHouseDefaultPort(protocol, ssl);
    }
    if (H2.equals(driver) && "tcp".equals(protocol)) {
      return 9092;
    }
    return DRIVER_TO_DEFAULT_PORT.get(driver);
  }

  @Nullable
  private static Integer resolveClickHouseDefaultPort(@Nullable String protocol, boolean ssl) {
    if (protocol == null || "http".equals(protocol)) {
      return ssl ? 8443 : 8123;
    }
    if ("https".equals(protocol)) {
      return 8443;
    }
    if ("native".equals(protocol) || "tcp".equals(protocol)) {
      return ssl ? 9440 : 9000;
    }
    if ("tcps".equals(protocol)) {
      return 9440;
    }
    if ("mysql".equals(protocol)) {
      return 9004;
    }
    if ("postgres".equals(protocol) || "postgresql".equals(protocol) || "pgsql".equals(protocol)) {
      return 9005;
    }
    if ("grpc".equals(protocol) || "grpcs".equals(protocol)) {
      return 9100;
    }
    return null;
  }

  private static String resolveDbSystemName(@Nullable String resolvedDriver) {
    // resolveDriver has already unwrapped a pooled driver, including a connection url that carries
    // the wrapped driver's own protocol, such as r2dbc:pool:clickhouse:http://host:8123/db
    return resolvedDriver != null
        ? DRIVER_TO_SYSTEM_NAME.getOrDefault(resolvedDriver, OTHER_SQL)
        : OTHER_SQL;
  }

  @Deprecated // to be removed in 3.0
  private static String resolveDbSystem(String systemName) {
    // the db.system.name values that are missing here are also valid db.system values
    return SYSTEM_NAME_TO_SYSTEM.getOrDefault(systemName, systemName);
  }
}
