/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal.parser;

import static io.opentelemetry.instrumentation.jdbc.internal.parser.UrlParsingUtils.splitQuery;
import static java.util.Collections.emptyMap;

import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Parses PostgreSQL JDBC connection strings.
 *
 * <p>Sample URLs:
 *
 * <ul>
 *   <li>postgresql://host:5432/db
 *   <li>postgresql://host/db?user=postgres
 *   <li>postgresql://user@host/db
 *   <li>pgsql://host:5432/db
 *   <li>postgresql://host/db?currentSchema=myschema
 * </ul>
 *
 * <p>PostgreSQL defaults to localhost:5432 when host/port are not specified.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class PostgresqlUrlParser implements JdbcUrlParser {

  // copied from DbAttributes.DbSystemNameValues
  private static final String POSTGRESQL = "postgresql";

  private static final String DEFAULT_HOST = "localhost";
  private static final int DEFAULT_PORT = 5432;

  public static final PostgresqlUrlParser INSTANCE = new PostgresqlUrlParser();

  private PostgresqlUrlParser() {}

  @Override
  public void parse(String jdbcUrl, ParseContext ctx) {
    ctx.system(POSTGRESQL);
    ctx.defaultHost(DEFAULT_HOST);
    ctx.defaultPort(DEFAULT_PORT);

    ctx.applyUserProperty();

    boolean validUri = GenericUrlParser.INSTANCE.parseUri(jdbcUrl, ctx, DEFAULT_PORT);
    Map<String, String> params = extractQueryParams(jdbcUrl);
    if (validUri) {
      ctx.applyCommonParams(params);
    }

    String schema = params.get("currentSchema");
    if (schema == null) {
      schema = extractCurrentSchema(ctx.props());
    }
    if (schema == null && ctx.user() != null) {
      // Fall back to user as schema if no currentSchema param
      schema = ctx.user();
    }

    // Format namespace as database|schema (only when schema is available)
    String database = ctx.databaseName();
    if (database != null && schema != null) {
      ctx.namespace(database + "|" + schema);
    }
  }

  private static Map<String, String> extractQueryParams(String jdbcUrl) {
    int queryIndex = jdbcUrl.indexOf('?');
    if (queryIndex < 0) {
      return emptyMap();
    }
    return splitQuery(jdbcUrl.substring(queryIndex + 1), "&", PostgresqlUrlParser::normalizeKey);
  }

  private static String normalizeKey(String key) {
    String lower = key.toLowerCase(Locale.ROOT);
    // PostgreSQL uses exact names for the parameters that determine the schema.
    return "user".equals(lower) || "currentschema".equals(lower) ? key : lower;
  }

  private static String extractCurrentSchema(Properties props) {
    if (props == null) {
      return null;
    }
    String currentSchema = props.getProperty("currentSchema");
    return currentSchema == null || currentSchema.isEmpty() ? null : currentSchema;
  }
}
