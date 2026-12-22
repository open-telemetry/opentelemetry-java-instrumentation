/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.SqlClientAttributesGetter;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.SqlDialect;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.SqlResponseStatusCodeUtil;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.instrumentation.jdbc.internal.dbinfo.DbInfo;
import java.sql.SQLException;
import java.util.Collection;
import java.util.Map;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class JdbcAttributesGetter implements SqlClientAttributesGetter<DbRequest, Void> {

  private static final String POLARDB = "polardb";
  private static final String SQLITE = "sqlite";
  private static final String OCEANBASE = "oceanbase";

  // copied from DbIncubatingAttributes.DbSystemNameIncubatingValues
  private static final String CLICKHOUSE = "clickhouse";
  private static final String DERBY = "derby";
  private static final String H2DATABASE = "h2database";
  private static final String HSQLDB = "hsqldb";
  private static final String IBM_DB2 = "ibm.db2";

  @Override
  public String getDbSystemName(DbRequest request) {
    return request.getDbInfo().getDbSystemName();
  }

  @Nullable
  @Override
  public String getDbNamespace(DbRequest request) {
    return request.getDbInfo().getDbNamespace();
  }

  @Override
  public SqlDialect getSqlDialect(DbRequest request) {
    String dbSystemName = getDbSystemName(request);
    if (POLARDB.equals(dbSystemName)) {
      // The JDBC driver for PolarDB's Oracle-compatible edition uses PostgreSQL's wire protocol.
      // https://www.alibabacloud.com/help/en/polardb/polardb-for-oracle/jdbc-o-1-0
      return SqlDialect.forDbSystemName("postgresql");
    }
    return SqlDialect.forDbSystemName(dbSystemName);
  }

  @Override
  public Collection<String> getRawQueryTexts(DbRequest request) {
    return request.getQueryTexts();
  }

  @Override
  public Long getDbOperationBatchSize(DbRequest request) {
    return request.getBatchSize();
  }

  @Nullable
  @Override
  public String getErrorType(
      DbRequest request, @Nullable Void response, @Nullable Throwable error) {
    if (!(error instanceof SQLException)) {
      return error == null ? null : error.getClass().getName();
    }
    String responseStatusCode = getSqlResponseStatusCode(request, (SQLException) error);
    if (responseStatusCode != null && !"00000".equals(responseStatusCode)) {
      return responseStatusCode;
    }
    return error.getClass().getName();
  }

  @Nullable
  @Override
  public String getDbResponseStatusCode(
      DbRequest request, @Nullable Void response, @Nullable Throwable error) {
    if (!(error instanceof SQLException)) {
      return null;
    }
    return getSqlResponseStatusCode(request, (SQLException) error);
  }

  @Nullable
  private String getSqlResponseStatusCode(DbRequest request, SQLException sqlException) {
    String dbSystemName = getDbSystemName(request);
    String sqlState = sqlException.getSQLState();
    // Derby's embedded driver reports severity in getErrorCode().
    if (DERBY.equals(dbSystemName) && sqlState != null && !sqlState.isEmpty()) {
      return sqlState;
    }

    int errorCode =
        SQLITE.equals(dbSystemName)
            ? SqliteErrorCode.get(sqlException)
            : sqlException.getErrorCode();
    // Some Db2 JDBC drivers use -99999 as a placeholder for driver-generated errors.
    // Use SQLSTATE instead when available.
    String vendorCode =
        errorCode == 0 || (IBM_DB2.equals(dbSystemName) && errorCode == -99999)
            ? null
            : Integer.toString(errorCode);
    // HyperSQL uses -1 in 2.0.0 and 5800 in 2.7.4 for unmapped SIGNAL SQLSTATEs.
    if (HSQLDB.equals(dbSystemName) && (errorCode == -1 || errorCode == 5800)) {
      return SqlResponseStatusCodeUtil.getResponseStatusCode(dbSystemName, sqlState, vendorCode);
    }
    if (vendorCode != null
        && (CLICKHOUSE.equals(dbSystemName)
            || HSQLDB.equals(dbSystemName)
            || OCEANBASE.equals(dbSystemName)
            || (H2DATABASE.equals(dbSystemName) && h2DerivesSqlState(sqlException)))) {
      return vendorCode;
    }
    return SqlResponseStatusCodeUtil.getResponseStatusCode(dbSystemName, sqlState, vendorCode);
  }

  private static boolean h2DerivesSqlState(SQLException exception) {
    SQLException source = exception;
    if ("org.h2.jdbc.JdbcBatchUpdateException".equals(exception.getClass().getName())) {
      // H2 copies the first batch failure's codes into the batch exception.
      source = exception.getNextException();
      if (source == null) {
        return false;
      }
    }
    if (!source.getClass().getName().startsWith("org.h2.jdbc.JdbcSQL")) {
      return false;
    }

    // H2's numeric factories derive SQLSTATE. Callback wrappers and TCP decoding can construct
    // the same exception types with a supplied SQLSTATE, so require a numeric factory call.
    StackTraceElement[] frames = source.getStackTrace();
    String factoryClass = "org.h2.message.DbException";
    String factoryMethod = "getJdbcSQLException";
    if (frames.length < 2
        || !factoryClass.equals(frames[0].getClassName())
        || !factoryMethod.equals(frames[0].getMethodName())
        || !factoryClass.equals(frames[1].getClassName())) {
      return false;
    }
    String caller = frames[1].getMethodName();
    return factoryMethod.equals(caller) || "get".equals(caller) || "getSyntaxError".equals(caller);
  }

  @Override
  public Map<String, String> getDbQueryParameters(DbRequest request) {
    return request.getPreparedStatementParameters();
  }

  @Override
  public boolean isParameterizedQuery(DbRequest request, int queryIndex) {
    // JDBC does not support mixed parameterization within a single request.
    return request.isParameterizedQuery();
  }

  @Nullable
  @Override
  public String getServerAddress(DbRequest request) {
    DbInfo dbInfo = request.getDbInfo();
    ServerTarget target = dbInfo.getConfiguredServerTarget();
    return target == null ? null : target.getAddress();
  }

  @Nullable
  @Override
  public Integer getServerPort(DbRequest request) {
    DbInfo dbInfo = request.getDbInfo();
    ServerTarget target = dbInfo.getConfiguredServerTarget();
    return target == null ? null : target.getPort();
  }
}
