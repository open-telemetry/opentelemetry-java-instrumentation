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
import java.util.logging.Logger;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class JdbcUtils {

  private static final Logger logger = Logger.getLogger(JdbcUtils.class.getName());

  private static final ClassValue<C3p0ConnectionField> c3p0Fields =
      new ClassValue<C3p0ConnectionField>() {
        @Override
        protected C3p0ConnectionField computeValue(Class<?> type) {
          return new C3p0ConnectionField();
        }
      };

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
      C3p0ConnectionField c3p0Field = null;
      if (connection.getClass().getName().equals("com.mchange.v2.c3p0.impl.NewProxyConnection")) {
        c3p0Field = c3p0Fields.get(connection.getClass());
        Field inner = c3p0Field.inner;
        if (inner != null) {
          return (Connection) inner.get(connection);
        }
      }

      try {
        // unwrap the connection to cache the underlying actual connection and to not cache proxy
        // objects
        if (connection.isWrapperFor(Connection.class)) {
          connection = connection.unwrap(Connection.class);
        }
      } catch (Exception | AbstractMethodError ignored) {
        if (connection != null && c3p0Field != null) {
          // Attempt to work around c3p0 delegating to a connection that doesn't support
          // unwrapping.
          Field inner = connection.getClass().getDeclaredField("inner");
          inner.setAccessible(true);
          c3p0Field.inner = inner;
          return (Connection) inner.get(connection);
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
      if (url != null) {
        try {
          return JdbcConnectionUrlParser.parse(url, connection.getClientInfo());
        } catch (Throwable ignored) {
          // getClientInfo is likely not allowed.
          return JdbcConnectionUrlParser.parse(url, null);
        }
      } else {
        return DbInfo.DEFAULT;
      }
    } catch (SQLException ignored) {
      return DbInfo.DEFAULT;
    }
  }

  private JdbcUtils() {}

  private static final class C3p0ConnectionField {
    @Nullable private volatile Field inner;
  }
}
