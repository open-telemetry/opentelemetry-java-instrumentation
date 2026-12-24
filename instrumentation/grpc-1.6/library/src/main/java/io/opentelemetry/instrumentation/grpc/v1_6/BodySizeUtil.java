/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import static java.util.logging.Level.FINE;

import java.lang.reflect.Method;
import java.util.logging.Logger;
import javax.annotation.Nullable;

final class BodySizeUtil {
  private static final Logger logger = Logger.getLogger(BodySizeUtil.class.getName());

  @Nullable private static final Class<?> messageLiteClass = getMessageLiteClass();

  @Nullable
  private static final Method serializedSizeMethod =
      messageLiteClass != null ? getSerializedSizeMethod(messageLiteClass) : null;

  @Nullable
  private static Class<?> getMessageLiteClass() {
    try {
      return Class.forName("com.google.protobuf.MessageLite");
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

  static <T> Long getBodySize(T message) {
    if (messageLiteClass == null || serializedSizeMethod == null) {
      return null;
    }
    if (!messageLiteClass.isInstance(message)) {
      return null;
    }
    try {
      return ((Integer) serializedSizeMethod.invoke(message)).longValue();
    } catch (Throwable t) {
      logger.log(FINE, "Failed to get gRPC message body size", t);
      return null;
    }
  }

  private BodySizeUtil() {}
}
