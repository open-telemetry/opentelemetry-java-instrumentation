/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.nacosclient.v2_0;

import static java.util.Collections.emptyList;

import io.opentelemetry.context.propagation.TextMapGetter;
import java.util.Map;
import javax.annotation.Nullable;

/** Reads the context from the headers of a request the Nacos server pushes to the client. */
enum NacosRequestHeaderGetter implements TextMapGetter<NacosClientRequest> {
  INSTANCE;

  @Override
  public Iterable<String> keys(NacosClientRequest carrier) {
    Map<String, String> headers = carrier.request().getHeaders();
    return headers == null ? emptyList() : headers.keySet();
  }

  @Override
  @Nullable
  public String get(@Nullable NacosClientRequest carrier, String key) {
    if (carrier == null) {
      return null;
    }
    return carrier.request().getHeader(key);
  }
}
