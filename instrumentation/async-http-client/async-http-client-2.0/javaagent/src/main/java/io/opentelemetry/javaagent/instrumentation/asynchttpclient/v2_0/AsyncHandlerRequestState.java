/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;

final class AsyncHandlerRequestState<T> {
  private final AtomicReference<T> requestContext;

  AsyncHandlerRequestState(@Nullable T requestContext) {
    this.requestContext = new AtomicReference<>(requestContext);
  }

  @Nullable
  T get() {
    return requestContext.get();
  }

  @Nullable
  T take() {
    return requestContext.getAndSet(null);
  }
}
