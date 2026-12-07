/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;

import org.junit.jupiter.api.Test;

class AsyncHandlerRequestStateTest {

  @Test
  void clearingOldHandlerContextDoesNotClearReplacement() {
    AsyncHandlerRequestState<Object> state = new AsyncHandlerRequestState<>();
    Object original = new Object();
    Object replacement = new Object();
    state.set(original);

    assertThat(state.setIfAbsent(replacement)).isFalse();
    assertThat(state.get()).isSameAs(original);
    state.take();
    state.set(replacement);
    assertThat(state.clearIf(original)).isFalse();
    assertThat(state.get()).isSameAs(replacement);
  }
}
