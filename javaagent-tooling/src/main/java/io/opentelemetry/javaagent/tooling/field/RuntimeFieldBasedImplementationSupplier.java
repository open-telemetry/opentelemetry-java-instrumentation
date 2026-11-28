/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.field;

import static io.opentelemetry.javaagent.tooling.field.GeneratedVirtualFieldNames.getVirtualFieldImplementationClassName;

import io.opentelemetry.instrumentation.api.internal.RuntimeVirtualFieldSupplier;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.PrivilegedAction;

final class RuntimeFieldBasedImplementationSupplier
    implements RuntimeVirtualFieldSupplier.VirtualFieldSupplier {

  private static final ClassValue<Method> getVirtualFieldMethods =
      new ClassValue<Method>() {
        @Override
        protected Method computeValue(Class<?> type) {
          try {
            return type.getMethod("getVirtualField", Class.class, Class.class);
          } catch (NoSuchMethodException e) {
            throw new IllegalStateException("Failed to get VirtualField", e);
          }
        }
      };

  @Override
  public <U extends T, V extends F, T, F> VirtualField<U, V> find(
      Class<T> type, Class<F> fieldType, String fieldName) {
    if (System.getSecurityManager() == null) {
      return findInternal(type, fieldType, fieldName);
    }
    return java.security.AccessController.doPrivileged(
        (PrivilegedAction<VirtualField<U, V>>) () -> findInternal(type, fieldType, fieldName));
  }

  private static <U extends T, V extends F, T, F> VirtualField<U, V> findInternal(
      Class<T> type, Class<F> fieldType, String fieldName) {
    try {
      String virtualFieldImplClassName =
          getVirtualFieldImplementationClassName(
              type.getTypeName(), fieldType.getTypeName(), fieldName);
      Class<?> contextStoreClass = Class.forName(virtualFieldImplClassName, false, null);
      Method method = getVirtualFieldMethods.get(contextStoreClass);
      @SuppressWarnings("unchecked") // casting reflection result
      VirtualField<U, V> field = (VirtualField<U, V>) method.invoke(null, type, fieldType);
      return field;
    } catch (ClassNotFoundException e) {
      throw new IllegalStateException("VirtualField not found", e);
    } catch (IllegalAccessException | InvocationTargetException e) {
      throw new IllegalStateException("Failed to get VirtualField", e);
    }
  }
}
