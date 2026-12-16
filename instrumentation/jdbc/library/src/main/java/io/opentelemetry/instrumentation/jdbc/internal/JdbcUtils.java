/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static java.util.logging.Level.FINE;

import io.opentelemetry.instrumentation.jdbc.internal.dbinfo.DbInfo;
import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;
import java.util.logging.Logger;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class JdbcUtils {

  // copied from DbSystemNameIncubatingValues
  private static final String IBM_DB2 = "ibm.db2";

  private static final Logger logger = Logger.getLogger(JdbcUtils.class.getName());

  @Nullable private static Field c3poField = null;

  @Nullable
  public static Connection connectionFromStatement(Statement statement) {
    try {
      return unwrapConnection(statement.getConnection());
    } catch (Throwable t) {
      // Had some problem getting the connection.
      logger.log(FINE, "Could not get connection from a statement", t);
      return null;
    }
  }

  /** Returns the unwrapped connection or null if exception was thrown. */
  @Nullable
  public static Connection unwrapConnection(Connection connection) {
    try {
      if (c3poField != null) {
        if (connection.getClass().getName().equals("com.mchange.v2.c3p0.impl.NewProxyConnection")) {
          return (Connection) c3poField.get(connection);
        }
      }

      try {
        // unwrap the connection to cache the underlying actual connection and to not cache proxy
        // objects
        if (connection.isWrapperFor(Connection.class)) {
          connection = connection.unwrap(Connection.class);
        }
      } catch (Exception | AbstractMethodError ignored) {
        if (connection != null) {
          // Attempt to work around c3po delegating to an connection that doesn't support
          // unwrapping.
          Class<? extends Connection> connectionClass = connection.getClass();
          if (connectionClass.getName().equals("com.mchange.v2.c3p0.impl.NewProxyConnection")) {
            Field inner = connectionClass.getDeclaredField("inner");
            inner.setAccessible(true);
            c3poField = inner;
            return (Connection) c3poField.get(connection);
          }
        }

        // perhaps wrapping isn't supported?
        // ex: org.h2.jdbc.JdbcConnection v1.3.175
        // or: jdts.jdbc which always throws `AbstractMethodError` (at least up to version 1.3)
        // Stick with original connection.
      }
    } catch (Throwable t) {
      // Had some problem getting the connection.
      logger.log(FINE, "Could not unwrap connection", t);
      return null;
    }
    return connection;
  }

  public static DbInfo extractDbInfo(Connection connection) {
    // intentionally not using computeIfAbsent() since that would perform computeDbInfo() under a
    // lock, and computeDbInfo() calls back to the application code via Connection.getMetaData()
    // which could then result in a deadlock
    // (e.g. https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/4188)
    DbInfo dbInfo = JdbcData.CONNECTION_INFO.get(connection);
    if (dbInfo == null) {
      dbInfo = computeDbInfo(connection);
      JdbcData.CONNECTION_INFO.set(connection, JdbcData.intern(dbInfo));
    }
    return dbInfo;
  }

  public static DbInfo computeDbInfo(@Nullable Connection connection) {
    /*
     * Logic to get the DBInfo from a JDBC Connection, if the connection was not created via
     * Driver.connect, or it has never seen before, the connectionInfo map will return null and will
     * attempt to extract DBInfo from the connection. If the DBInfo can't be extracted, then the
     * connection will be stored with the DEFAULT DBInfo as the value in the connectionInfo map to
     * avoid retry overhead.
     */
    if (connection == null) {
      return DbInfo.DEFAULT;
    }
    try {
      DatabaseMetaData metaData = connection.getMetaData();
      String url = metaData.getURL();
      if (url == null) {
        return DbInfo.DEFAULT;
      }
      Properties props = null;
      try {
        props = connection.getClientInfo();
      } catch (Throwable ignored) {
        // Some drivers don't support getClientInfo().
      }
      DbInfo dbInfo = JdbcConnectionUrlParser.parse(url, props);
      return IBM_DB2.equals(dbInfo.getDbSystemName())
          ? withToolboxDriver(dbInfo, unwrapMetaData(metaData).getClass())
          : dbInfo;
    } catch (SQLException ignored) {
      return DbInfo.DEFAULT;
    }
  }

  private static DatabaseMetaData unwrapMetaData(DatabaseMetaData metaData) {
    try {
      if (metaData.isWrapperFor(DatabaseMetaData.class)) {
        return metaData.unwrap(DatabaseMetaData.class);
      }
    } catch (SQLException | AbstractMethodError e) {
      logger.log(FINE, "Could not unwrap JDBC metadata", e);
    }
    return metaData;
  }

  public static DbInfo parseDbInfoForConnection(
      String url, @Nullable Properties props, @Nullable Connection connection) {
    DbInfo dbInfo = JdbcConnectionUrlParser.parse(url, props);
    if (connection == null || !IBM_DB2.equals(dbInfo.getDbSystemName())) {
      return dbInfo;
    }
    Connection unwrapped = unwrapConnection(connection);
    return withToolboxDriver(dbInfo, (unwrapped == null ? connection : unwrapped).getClass());
  }

  public static DbInfo parseDbInfo(
      @Nullable String url,
      @Nullable Properties props,
      @Nullable Class<?> connectionOrMetadataType) {
    DbInfo dbInfo = JdbcConnectionUrlParser.parse(url, props);
    return IBM_DB2.equals(dbInfo.getDbSystemName())
        ? withToolboxDriver(dbInfo, connectionOrMetadataType)
        : dbInfo;
  }

  private static DbInfo withToolboxDriver(
      DbInfo dbInfo, @Nullable Class<?> connectionOrMetadataType) {
    // A jdbc:as400: URL can return a native Db2 connection or proxy another JDBC driver.
    for (Class<?> type = connectionOrMetadataType; type != null; type = type.getSuperclass()) {
      String name = type.getName();
      if (name.equals("com.ibm.as400.access.AS400JDBCConnection")
          || name.equals("com.ibm.as400.access.AS400JDBCDatabaseMetaData")) {
        return dbInfo.toBuilder().toolboxDriver(true).build();
      }
    }
    return dbInfo;
  }

  private JdbcUtils() {}
}
