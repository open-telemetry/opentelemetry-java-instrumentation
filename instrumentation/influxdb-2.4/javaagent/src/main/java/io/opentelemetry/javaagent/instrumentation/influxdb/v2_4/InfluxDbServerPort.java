/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.influxdb.v2_4;

import javax.annotation.Nullable;
import okhttp3.HttpUrl;

final class InfluxDbServerPort {

  @Nullable
  static Integer get(HttpUrl url) {
    int port = url.port();
    return port == HttpUrl.defaultPort(url.scheme()) ? null : port;
  }

  private InfluxDbServerPort() {}
}
