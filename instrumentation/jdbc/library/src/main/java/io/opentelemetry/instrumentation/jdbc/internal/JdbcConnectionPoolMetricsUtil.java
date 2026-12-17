/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.instrumentation.jdbc.internal.dbinfo.DbInfo;
import io.opentelemetry.instrumentation.jdbc.internal.parser.OracleUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.PostgresqlUrlParser;
import io.opentelemetry.instrumentation.jdbc.internal.parser.UrlParsingUtils;
import java.util.Properties;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class JdbcConnectionPoolMetricsUtil {

  public static String poolName(DbInfo dbInfo, @Nullable String explicitName, String fallbackName) {
    if (explicitName != null) {
      return explicitName;
    }

    String dbNamespace = dbInfo.getDbNamespace();
    if (dbNamespace != null && !dbNamespace.isEmpty()) {
      return dbNamespace;
    }

    ServerTarget target = dbInfo.getConfiguredServerTarget();
    if (target != null && !target.getAddress().isEmpty()) {
      return endpoint(target.getAddress(), target.getPort());
    }

    String dbSystemName = dbInfo.getDbSystemName();
    if (dbSystemName != null && !dbSystemName.isEmpty()) {
      return dbSystemName;
    }

    return fallbackName;
  }

  public static DbInfo dbInfo(Properties properties) {
    DbInfo.Builder dbInfoBuilder = DbInfo.builder();

    String serverName = getPropertyValue(properties, "serverName");
    if (serverName != null && !serverName.isEmpty()) {
      serverName = UrlParsingUtils.stripIpv6Brackets(serverName);
    }

    Integer serverPort = UrlParsingUtils.parsePort(getPropertyValue(properties, "portNumber"));
    if (serverName != null && !serverName.isEmpty()) {
      dbInfoBuilder.configuredServerTarget(ServerTarget.create(serverName, serverPort));
    }

    String databaseName = getPropertyValue(properties, "databaseName");
    if (databaseName != null && !databaseName.isEmpty()) {
      dbInfoBuilder.dbNamespace(databaseName);
    }

    return dbInfoBuilder.build();
  }

  public static Attributes databaseAttributes(DbInfo dbInfo) {
    return databaseAttributes(dbInfo, null);
  }

  // Normalize only the emitted attributes, not the endpoint used to derive the pool name.
  public static Attributes databaseAttributes(DbInfo dbInfo, @Nullable String dataSourceClassName) {
    String dbSystemName = dbInfo.getDbSystemName();
    Integer defaultPort = null;
    if (dataSourceClassName != null) {
      switch (dataSourceClassName) {
        case "org.postgresql.ds.PGSimpleDataSource":
        case "org.postgresql.ds.PGPoolingDataSource":
        case "org.postgresql.ds.PGConnectionPoolDataSource":
        case "org.postgresql.xa.PGXADataSource":
          dbSystemName = PostgresqlUrlParser.POSTGRESQL;
          defaultPort = PostgresqlUrlParser.DEFAULT_PORT;
          break;
        case "oracle.jdbc.pool.OracleDataSource":
        case "oracle.jdbc.pool.OracleConnectionPoolDataSource":
        case "oracle.jdbc.xa.client.OracleXADataSource":
          dbSystemName = OracleUrlParser.ORACLE_DB;
          defaultPort = OracleUrlParser.DEFAULT_PORT;
          break;
        default:
          break;
      }
    }

    AttributesBuilder attributes = Attributes.builder();
    attributes.put(DB_SYSTEM_NAME, dbSystemName);
    attributes.put(DB_NAMESPACE, dbInfo.getDbNamespace());
    ServerTarget target = dbInfo.getConfiguredServerTarget();
    if (target != null) {
      attributes.put(SERVER_ADDRESS, target.getAddress());
      Integer port = target.getPort();
      if (port != null && !port.equals(defaultPort)) {
        attributes.put(SERVER_PORT, port.longValue());
      }
    }
    return attributes.build();
  }

  private static String endpoint(String address, @Nullable Integer port) {
    if (address.indexOf(',') >= 0) {
      return address;
    }

    if (port == null) {
      return address;
    }

    StringBuilder endpoint = new StringBuilder();
    if (address.indexOf(':') >= 0) {
      endpoint.append('[').append(address).append(']');
    } else {
      endpoint.append(address);
    }
    endpoint.append(':').append(port);
    return endpoint.toString();
  }

  @Nullable
  private static String getPropertyValue(Properties properties, String name) {
    Object value = properties.get(name);
    return value == null ? properties.getProperty(name) : value.toString();
  }

  private JdbcConnectionPoolMetricsUtil() {}
}
