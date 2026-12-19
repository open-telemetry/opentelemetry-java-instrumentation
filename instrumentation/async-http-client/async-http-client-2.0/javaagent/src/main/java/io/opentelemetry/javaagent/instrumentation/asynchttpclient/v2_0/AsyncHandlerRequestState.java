/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;

final class AsyncHandlerRequestState {
  private final AtomicReference<RequestContext> requestContext;

  AsyncHandlerRequestState(RequestContext requestContext) {
    this.requestContext = new AtomicReference<>(requestContext);
  }

  @Nullable
  RequestContext get() {
    return requestContext.get();
  }

  @Nullable
  RequestContext take() {
    return requestContext.getAndSet(null);
  }
}
