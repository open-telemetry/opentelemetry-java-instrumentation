/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import io.opentelemetry.instrumentation.micrometer.v1_5.internal.ObservableCallbackRegistrar;
import io.opentelemetry.javaagent.bootstrap.WeakRefConsumer;
import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

final class ClassLoaderScopedCallbackRegistrar implements ObservableCallbackRegistrar {

  static final ClassLoaderScopedCallbackRegistrar INSTANCE =
      new ClassLoaderScopedCallbackRegistrar();

  // Keep callbacks alive with the instrumentation module, not with the SDK.
  private static final Set<Consumer<?>> retainedCallbacks =
      Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

  private ClassLoaderScopedCallbackRegistrar() {}

  @Override
  public <T> AutoCloseable register(
      Consumer<T> callback, Function<Consumer<T>, AutoCloseable> buildWithCallback) {
    WeakReference<Consumer<T>> callbackRef = new WeakReference<>(callback);
    WeakRefConsumer<T> weakCallback = new WeakRefConsumer<>(callbackRef);
    AutoCloseable sdkHandle = buildWithCallback.apply(weakCallback);
    weakCallback.closeWhenCollected(sdkHandle);
    AutoCloseable meterHandle = () -> closeAndReleaseCallback(sdkHandle, callbackRef);
    retainedCallbacks.add(callback);
    return meterHandle;
  }

  private static void closeAndReleaseCallback(
      AutoCloseable sdkHandle, WeakReference<? extends Consumer<?>> callbackRef) throws Exception {
    try {
      sdkHandle.close();
    } finally {
      Consumer<?> callback = callbackRef.get();
      if (callback != null) {
        retainedCallbacks.remove(callback);
      }
    }
  }
}
