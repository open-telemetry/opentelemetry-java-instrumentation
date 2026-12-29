/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.v4_1;

import io.opentelemetry.instrumentation.testing.junit.http.HttpServerTestOptions;

public class Netty41LatestHttp2ServerTest extends Netty41LatestServerTest {
  @Override
  protected void configure(HttpServerTestOptions options) {
    super.configure(options);
    options.setUseHttp2(true);
  }
}
