/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

class GetterMethodFactory {

  private final ClassValue<ConcurrentHashMap<String, Method>> getterCache =
      new ClassValue<ConcurrentHashMap<String, Method>>() {
        @Override
        protected ConcurrentHashMap<String, Method> computeValue(Class<?> type) {
          return new ConcurrentHashMap<>();
        }
      };

  Method forField(Class<?> clazz, String fieldName) throws NoSuchMethodException {
    ConcurrentHashMap<String, Method> methods = getterCache.get(clazz);
    Method method = methods.get(fieldName);
    if (method == null) {
      // getter in AWS SDK is lowercased field name
      method = clazz.getMethod(unCapitalize(fieldName));
      methods.put(fieldName, method);
    }
    return method;
  }

  private static String unCapitalize(String string) {
    return string.substring(0, 1).toLowerCase(Locale.ROOT) + string.substring(1);
  }
}
