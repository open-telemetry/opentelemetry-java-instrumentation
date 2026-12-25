/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.thrift.v0_13;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ThriftRequestTest {

  @Test
  void headersAreUnmodifiableAndReflectBackingMapChanges() {
    Map<String, String> headers = new HashMap<>();
    headers.put("traceparent", "parent");
    ThriftRequest request = new ThriftRequest("method", "service", null, headers);
    Map<String, String> view = request.getHeaders();

    assertThatThrownBy(() -> view.put("traceparent", "other"))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(view::clear).isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> view.keySet().remove("traceparent"))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> view.entrySet().iterator().next().setValue("other"))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThat(request.getHeaders()).containsExactlyEntriesOf(headers);

    headers.put("tracestate", "vendor=value");
    assertThat(view).containsEntry("tracestate", "vendor=value");
  }
}
