/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.semconv.http;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.internal.HttpClientRequestResendCountUtil;
import org.junit.jupiter.api.Test;

class HttpClientRequestResendCountTest {

  @Test
  void resendCountShouldBeZeroWhenNotInitialized() {
    assertThat(HttpClientRequestResendCount.getAndIncrement(Context.root())).isEqualTo(0);
    assertThat(HttpClientRequestResendCount.getAndIncrement(Context.root())).isEqualTo(0);
  }

  @Test
  void incrementResendCount() {
    Context context = HttpClientRequestResendCount.initialize(Context.root());

    assertThat(HttpClientRequestResendCount.getAndIncrement(context)).isEqualTo(0);
    assertThat(HttpClientRequestResendCount.getAndIncrement(context)).isEqualTo(1);
  }

  @Test
  void copiesCounterWithoutReplacingTargetContext() {
    ContextKey<String> key = ContextKey.named("caller");
    Context source = HttpClientRequestResendCount.initialize(Context.root().with(key, "source"));
    Context target = HttpClientRequestResendCount.initialize(Context.root().with(key, "target"));
    HttpClientRequestResendCount.getAndIncrement(target);

    Context copied = HttpClientRequestResendCountUtil.copyTo(source, target);

    assertThat(copied.get(key)).isEqualTo("target");
    assertThat(HttpClientRequestResendCount.getAndIncrement(copied)).isEqualTo(0);
    assertThat(HttpClientRequestResendCount.getAndIncrement(source)).isEqualTo(1);
    assertThat(HttpClientRequestResendCount.get(target)).isEqualTo(1);
  }

  @Test
  void copyingUninitializedCounterLeavesTargetUnchanged() {
    Context target = HttpClientRequestResendCount.initialize(Context.root());
    HttpClientRequestResendCount.getAndIncrement(target);

    Context copied = HttpClientRequestResendCountUtil.copyTo(Context.root(), target);

    assertThat(copied).isSameAs(target);
    assertThat(HttpClientRequestResendCount.get(target)).isEqualTo(1);
  }
}
