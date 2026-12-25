/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.thrift.v0_13;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ThriftRequestTest {

  @Test
  void headersAreUnmodifiable() {
    Map<String, String> headers = new HashMap<>();
    headers.put("traceparent", "parent");
    ThriftRequest request = new ThriftRequest("method", "service", null, headers);

    assertThatThrownBy(() -> request.getHeaders().keySet().remove("traceparent"))
        .isInstanceOf(UnsupportedOperationException.class);
  }
}
