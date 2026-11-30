/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.http;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import org.junit.jupiter.api.Test;

class HttpClientUrlTemplateTest {
  @Test
  void createsContextWithoutMakingItCurrent() {
    Context original = Context.current();
    ContextKey<String> key = ContextKey.named("caller-value");
    Context parent = original.with(key, "caller");

    Context context = HttpClientUrlTemplate.createContext(parent, "/items/{id}");

    assertThat(Context.current()).isSameAs(original);
    assertThat(HttpClientUrlTemplate.get(parent)).isNull();
    assertThat(HttpClientUrlTemplate.get(context)).isEqualTo("/items/{id}");
    assertThat(context.get(key)).isEqualTo("caller");
    try (Scope ignored = context.makeCurrent()) {
      assertThat(HttpClientUrlTemplate.get(Context.current())).isEqualTo("/items/{id}");
    }
    assertThat(Context.current()).isSameAs(original);
  }

  @Test
  void existingScopeApiRestoresNestedTemplate() {
    Context original = Context.current();
    try (Scope ignored = HttpClientUrlTemplate.with(original, "/items/{id}")) {
      Context outer = Context.current();
      try (Scope nested = HttpClientUrlTemplate.with(outer, "/users/{id}")) {
        assertThat(HttpClientUrlTemplate.get(Context.current())).isEqualTo("/users/{id}");
      }
      assertThat(Context.current()).isSameAs(outer);
      assertThat(HttpClientUrlTemplate.get(Context.current())).isEqualTo("/items/{id}");
    }
    assertThat(Context.current()).isSameAs(original);
  }
}
