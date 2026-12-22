/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

// Includes work from:
/*
 * Copyright 2017-2021 The OpenTracing Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except
 * in compliance with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed under the License
 * is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express
 * or implied. See the License for the specific language governing permissions and limitations under
 * the License.
 */

package io.opentelemetry.instrumentation.jdbc.datasource;

import static io.opentelemetry.instrumentation.jdbc.internal.JdbcUtils.computeDbInfo;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.SqlCommenter;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.jdbc.internal.DbRequest;
import io.opentelemetry.instrumentation.jdbc.internal.OpenTelemetryConnection;
import io.opentelemetry.instrumentation.jdbc.internal.ThrowingSupplier;
import io.opentelemetry.instrumentation.jdbc.internal.dbinfo.DbInfo;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import javax.sql.DataSource;

/** OpenTelemetry {@link DataSource} implementation. */
public class OpenTelemetryDataSource implements DataSource, AutoCloseable {

  private final DataSource delegate;
  private final Instrumenter<DataSource, DbInfo> dataSourceInstrumenter;
  private final Instrumenter<DbRequest, Void> statementInstrumenter;
  private final Instrumenter<DbRequest, Void> transactionInstrumenter;
  private final boolean captureQueryParameters;
  private final SqlCommenter sqlCommenter;

  /**
   * Create a OpenTelemetry DataSource wrapping another DataSource.
   *
   * @param delegate the DataSource to wrap
   * @param dataSourceInstrumenter the DataSource Instrumenter to use
   * @param statementInstrumenter the Statement Instrumenter to use
   * @param sqlCommenter helper class for augment sql queries with a comment containing the tracing
   *     information
   */
  OpenTelemetryDataSource(
      DataSource delegate,
      Instrumenter<DataSource, DbInfo> dataSourceInstrumenter,
      Instrumenter<DbRequest, Void> statementInstrumenter,
      Instrumenter<DbRequest, Void> transactionInstrumenter,
      boolean captureQueryParameters,
      SqlCommenter sqlCommenter) {
    this.delegate = delegate;
    this.dataSourceInstrumenter = dataSourceInstrumenter;
    this.statementInstrumenter = statementInstrumenter;
    this.transactionInstrumenter = transactionInstrumenter;
    this.captureQueryParameters = captureQueryParameters;
    this.sqlCommenter = sqlCommenter;
  }

  @Override
  public Connection getConnection() throws SQLException {
    return wrapCall(delegate::getConnection);
  }

  @Override
  public Connection getConnection(@Nullable String username, @Nullable String password)
      throws SQLException {
    return wrapCall(() -> delegate.getConnection(username, password));
  }

  @Override
  public PrintWriter getLogWriter() throws SQLException {
    return delegate.getLogWriter();
  }

  @Override
  public void setLogWriter(PrintWriter out) throws SQLException {
    delegate.setLogWriter(out);
  }

  @Override
  public int getLoginTimeout() throws SQLException {
    return delegate.getLoginTimeout();
  }

  @Override
  public void setLoginTimeout(int seconds) throws SQLException {
    delegate.setLoginTimeout(seconds);
  }

  @Override
  public Logger getParentLogger() throws SQLFeatureNotSupportedException {
    return delegate.getParentLogger();
  }

  @Override
  public <T> T unwrap(Class<T> iface) throws SQLException {
    return delegate.unwrap(iface);
  }

  @Override
  public boolean isWrapperFor(Class<?> iface) throws SQLException {
    return delegate.isWrapperFor(iface);
  }

  @Override
  public void close() throws Exception {
    if (delegate instanceof AutoCloseable) {
      ((AutoCloseable) delegate).close();
    }
  }

  private Connection wrapCall(ThrowingSupplier<Connection, SQLException> getConnection)
      throws SQLException {
    Context parentContext = Context.current();

    if (!Span.fromContext(parentContext).getSpanContext().isValid()
        || !dataSourceInstrumenter.shouldStart(parentContext, delegate)) {
      // this instrumentation is already very noisy, and calls to getConnection outside of an
      // existing trace do not tend to be very interesting
      Connection connection = getConnection.call();
      return wrapConnection(connection, computeDbInfo(connection));
    }

    Context context = dataSourceInstrumenter.start(parentContext, delegate);
    Connection connection = null;
    DbInfo dbInfo;
    Throwable error = null;
    try (Scope ignored = context.makeCurrent()) {
      connection = getConnection.call();
    } catch (Throwable t) {
      error = t;
      throw t;
    } finally {
      dbInfo = computeDbInfo(connection);
      dataSourceInstrumenter.end(context, delegate, dbInfo, error);
    }
    return wrapConnection(connection, dbInfo);
  }

  private Connection wrapConnection(Connection connection, DbInfo dbInfo) {
    return OpenTelemetryConnection.create(
        connection,
        dbInfo,
        statementInstrumenter,
        transactionInstrumenter,
        captureQueryParameters,
        sqlCommenter);
  }
}
