/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.nacosclient.v2_0;

import io.opentelemetry.context.propagation.TextMapSetter;
import javax.annotation.Nullable;

/** Injects the context into the headers that Nacos sends in the gRPC payload metadata. */
enum NacosRequestHeaderSetter implements TextMapSetter<NacosClientRequest> {
  INSTANCE;

  @Override
  public void set(@Nullable NacosClientRequest carrier, String key, String value) {
    if (carrier == null) {
      return;
    }
    carrier.request().putHeader(key, value);
  }
}
