/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal.parser;

/**
 * Parser for Alibaba PolarDB JDBC URLs.
 *
 * <p>Sample URLs: {@code jdbc:polardb://server_name:1901/dbname} and {@code
 * jdbc:polardb2://server_name/dbname}.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class PolardbUrlParser implements JdbcUrlParser {

  private static final String SYSTEM = "polardb";
  private static final int LEGACY_DEFAULT_PORT = 1521;
  private static final int POLARDB2_DEFAULT_PORT = 5432;

  public static final PolardbUrlParser INSTANCE = new PolardbUrlParser();

  private PolardbUrlParser() {}

  @Override
  public void parse(String jdbcUrl, ParseContext ctx) {
    int defaultPort = "polardb2".equals(ctx.type()) ? POLARDB2_DEFAULT_PORT : LEGACY_DEFAULT_PORT;
    ctx.system(SYSTEM);
    ctx.defaultPort(defaultPort);

    ctx.applyUserProperty();

    GenericUrlParser.INSTANCE.parse(jdbcUrl, ctx, defaultPort);
  }
}
