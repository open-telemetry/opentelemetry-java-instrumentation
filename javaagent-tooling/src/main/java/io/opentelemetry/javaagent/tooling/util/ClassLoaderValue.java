/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.util;

import static io.opentelemetry.javaagent.tooling.util.ClassLoaderMap.defaultInjector;

import io.opentelemetry.javaagent.tooling.util.ClassLoaderMap.Injector;
import java.util.function.Supplier;
import javax.annotation.Nullable;

/**
 * Associate value with a class loader. Added value will behave as if it was stored in a field in
 * the class loader object, meaning that the value can be garbage collected once the class loader is
 * garbage collected and referencing the class loader from the value will not prevent garbage
 * collector from collecting the class loader.
 */
public final class ClassLoaderValue<T> {

  private final Injector classInjector;

  public ClassLoaderValue() {
    this(defaultInjector());
  }

  // visible for testing
  ClassLoaderValue(Injector classInjector) {
    this.classInjector = classInjector;
  }

  @Nullable
  @SuppressWarnings("unchecked") // we lose generic type when storing it in ClassLoaderMap
  public T get(ClassLoader classLoader) {
    return (T) ClassLoaderMap.get(classLoader, classInjector, this);
  }

  // only used by tests
  public void put(ClassLoader classLoader, T value) {
    ClassLoaderMap.put(classLoader, classInjector, this, value);
  }

  @SuppressWarnings("unchecked") // we lose generic type when storing it in ClassLoaderMap
  public T computeIfAbsent(ClassLoader classLoader, Supplier<? extends T> value) {
    return (T) ClassLoaderMap.computeIfAbsent(classLoader, classInjector, this, value);
  }
}
