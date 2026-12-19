/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.micrometer.v1_5.internal;

import java.lang.ref.WeakReference;
import java.util.function.Consumer;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public class CallbackFactory {

  // The agent overrides this to use a bootstrap-defined wrapper instead of a module helper.
  public <T> Consumer<T> wrap(Consumer<T> callback) {
    WeakReference<Consumer<T>> reference = new WeakReference<>(callback);
    return measurement -> {
      Consumer<T> liveCallback = reference.get();
      if (liveCallback != null) {
        liveCallback.accept(measurement);
      }
    };
  }
}
