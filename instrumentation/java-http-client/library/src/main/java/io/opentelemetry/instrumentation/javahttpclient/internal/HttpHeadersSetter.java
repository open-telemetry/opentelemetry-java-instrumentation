/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.javahttpclient.internal;

import static java.util.Collections.singletonList;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.ContextPropagators;
import java.net.http.HttpHeaders;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class HttpHeadersSetter {

  private final ContextPropagators contextPropagators;

  public HttpHeadersSetter(ContextPropagators contextPropagators) {
    this.contextPropagators = contextPropagators;
  }

  public HttpHeaders inject(HttpHeaders original, Context context) {
    Map<String, List<String>> headerMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    headerMap.putAll(original.map());

    contextPropagators
        .getTextMapPropagator()
        .inject(
            context,
            headerMap,
            (carrier, key, value) -> {
              if (carrier != null) {
                // TreeMap.put preserves the existing key when a case-insensitive match is found,
                // so remove first to ensure the injected header name replaces any differently cased
                // key.
                carrier.remove(key);
                carrier.put(key, singletonList(value));
              }
            });

    return HttpHeaders.of(headerMap, (s, s2) -> true);
  }
}
