/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;

final class AsyncHandlerRequestState<T> {
  private final AtomicReference<T> requestContext = new AtomicReference<>();

  @Nullable
  T get() {
    return requestContext.get();
  }

  void set(T requestContext) {
    this.requestContext.set(requestContext);
  }

  boolean setIfAbsent(T requestContext) {
    return this.requestContext.compareAndSet(null, requestContext);
  }

  @Nullable
  T take() {
    return requestContext.getAndSet(null);
  }

  boolean clearIf(T requestContext) {
    return this.requestContext.compareAndSet(requestContext, null);
  }
}
