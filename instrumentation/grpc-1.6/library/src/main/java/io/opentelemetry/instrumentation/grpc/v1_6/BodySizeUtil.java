/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import java.lang.reflect.Method;
import javax.annotation.Nullable;

final class BodySizeUtil {
  private static final ClassValue<Method> serializedSizeMethods =
      new ClassValue<Method>() {
        @Nullable
        @Override
        protected Method computeValue(Class<?> type) {
          Class<?> messageLiteClass = getMessageLiteClass(type);
          return messageLiteClass != null && messageLiteClass.isAssignableFrom(type)
              ? getSerializedSizeMethod(messageLiteClass)
              : null;
        }
      };

  @Nullable
  private static Class<?> getMessageLiteClass(Class<?> messageClass) {
    try {
      return Class.forName("com.google.protobuf.MessageLite", false, messageClass.getClassLoader());
    } catch (Exception ignored) {
      return null;
    }
  }

  @Nullable
  private static Method getSerializedSizeMethod(Class<?> clazz) {
    try {
      return clazz.getMethod("getSerializedSize");
    } catch (NoSuchMethodException ignored) {
      return null;
    }
  }

  @Nullable
  static <T> Long getBodySize(@Nullable T message) {
    if (message == null) {
      return null;
    }
    Method serializedSizeMethod = serializedSizeMethods.get(message.getClass());
    if (serializedSizeMethod == null) {
      return null;
    }
    try {
      return ((Integer) serializedSizeMethod.invoke(message)).longValue();
    } catch (Throwable ignored) {
      return null;
    }
  }

  private BodySizeUtil() {}
}
