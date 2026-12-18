/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal.parser;

/**
 * Parser for Alibaba Lindorm JDBC URLs.
 *
 * <p>Sample URLs:
 *
 * <ul>
 *   <li>jdbc:lindorm:table:url=http://server_name:30060/test
 *   <li>jdbc:lindorm:tsdb:url=http://server_name:8242/test
 *   <li>jdbc:lindorm:search:url=http://server_name:30070/test
 * </ul>
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class LindormUrlParser implements JdbcUrlParser {

  private static final String SYSTEM = "lindorm";
  private static final String URL_MARKER = ":url=";

  public static final LindormUrlParser INSTANCE = new LindormUrlParser();

  private LindormUrlParser() {}

  @Override
  public void parse(String jdbcUrl, ParseContext ctx) {
    ctx.system(SYSTEM);

    ctx.applyUserProperty();

    for (int marker = jdbcUrl.indexOf(':', "lindorm:".length());
        marker >= 0;
        marker = jdbcUrl.indexOf(':', marker + 1)) {
      if (jdbcUrl.regionMatches(true, marker, URL_MARKER, 0, URL_MARKER.length())) {
        String realUrl = jdbcUrl.substring(marker + URL_MARKER.length());
        GenericUrlParser.INSTANCE.parse(realUrl, ctx);
        return;
      }
    }
  }
}
