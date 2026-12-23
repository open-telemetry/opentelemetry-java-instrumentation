/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import io.opentelemetry.instrumentation.api.internal.cache.Cache;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import javax.annotation.Nullable;
import org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement;

final class BodySizeUtil {
  // Older Android runtimes do not have ClassValue.
  private static final boolean CLASS_VALUE_AVAILABLE = isClassValueAvailable();

  private static boolean isClassValueAvailable() {
    try {
      Class.forName("java.lang.ClassValue", false, BodySizeUtil.class.getClassLoader());
      return true;
    } catch (ClassNotFoundException ignored) {
      return false;
    }
  }

  @Nullable
  static Long getBodySize(@Nullable Object message) {
    if (message == null) {
      return null;
    }
    Class<?> type = message.getClass();
    Method serializedSizeMethod =
        CLASS_VALUE_AVAILABLE ? ClassValueMethodCache.find(type) : WeakMethodCache.find(type);
    if (serializedSizeMethod == null) {
      return null;
    }
    try {
      return ((Integer) serializedSizeMethod.invoke(message)).longValue();
    } catch (Throwable ignored) {
      return null;
    }
  }

  @Nullable
  private static Method findSerializedSizeMethod(Class<?> messageClass) {
    try {
      Class<?> messageLiteClass =
          Class.forName("com.google.protobuf.MessageLite", false, messageClass.getClassLoader());
      if (messageLiteClass.isAssignableFrom(messageClass)) {
        return messageLiteClass.getMethod("getSerializedSize");
      }
    } catch (ClassNotFoundException | NoSuchMethodException | SecurityException ignored) {
      // protobuf is optional
    }
    return null;
  }

  private BodySizeUtil() {}

  @IgnoreJRERequirement
  private static final class ClassValueMethodCache extends ClassValue<Method> {
    private static final ClassValueMethodCache INSTANCE = new ClassValueMethodCache();

    @Nullable
    private static Method find(Class<?> type) {
      return INSTANCE.get(type);
    }

    @Override
    @Nullable
    protected Method computeValue(Class<?> type) {
      return findSerializedSizeMethod(type);
    }
  }

  private static final class WeakMethodCache {
    private static final WeakReference<Method> MISSING_METHOD = new WeakReference<>(null);
    // Methods must be weakly held too: their declaring classes can keep the key's loader alive.
    private static final Cache<Class<?>, WeakReference<Method>> methods = Cache.weak();

    @Nullable
    private static Method find(Class<?> type) {
      WeakReference<Method> reference = methods.get(type);
      if (reference == MISSING_METHOD) {
        return null;
      }
      Method method = reference == null ? null : reference.get();
      if (method == null) {
        method = findSerializedSizeMethod(type);
        methods.put(type, method == null ? MISSING_METHOD : new WeakReference<>(method));
      }
      return method;
    }
  }
}
