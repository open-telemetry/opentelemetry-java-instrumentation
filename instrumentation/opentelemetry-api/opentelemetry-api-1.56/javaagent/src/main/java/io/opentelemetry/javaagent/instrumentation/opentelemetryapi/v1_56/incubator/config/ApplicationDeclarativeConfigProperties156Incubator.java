/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_56.incubator.config;

import static java.util.Objects.requireNonNull;
import static java.util.stream.Collectors.toList;

import io.opentelemetry.api.config.DeclarativeConfigProperties;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import javax.annotation.Nullable;

final class ApplicationDeclarativeConfigProperties156Incubator {

  private ApplicationDeclarativeConfigProperties156Incubator() {}

  static Object create(DeclarativeConfigProperties config, Class<?> applicationType) {
    return Proxy.newProxyInstance(
        applicationType.getClassLoader(),
        new Class<?>[] {applicationType},
        (proxy, method, args) -> invoke(config, applicationType, proxy, method, args));
  }

  @Nullable
  private static Object invoke(
      DeclarativeConfigProperties config,
      Class<?> applicationType,
      Object proxy,
      Method method,
      @Nullable Object[] args) {
    if (method.getDeclaringClass() == Object.class) {
      switch (method.getName()) {
        case "equals":
          return proxy == requireNonNull(args)[0];
        case "hashCode":
          return System.identityHashCode(proxy);
        case "toString":
          return "DeclarativeConfigProperties";
        default:
          throw new IllegalStateException("Unexpected Object method: " + method);
      }
    }
    if (method.getName().equals("getComponentLoader")) {
      throw new application.io.opentelemetry.api.incubator.config.DeclarativeConfigException(
          "getComponentLoader is not supported in application code. "
              + "It is only used to set up the OpenTelemetry SDK in the agent.");
    }
    if (method.getName().equals("getPropertyKeys")) {
      return config.getPropertyKeys();
    }
    requireNonNull(args);
    String name = (String) args[0];
    @Nullable Object result;
    switch (method.getName()) {
      case "getString":
        result = config.getString(name);
        break;
      case "getBoolean":
        result = config.getBoolean(name);
        break;
      case "getInt":
        result = config.getInt(name);
        break;
      case "getLong":
        result = config.getLong(name);
        break;
      case "getDouble":
        result = config.getDouble(name);
        break;
      case "isString":
        return config.isString(name);
      case "isBoolean":
        return config.isBoolean(name);
      case "isInt":
        return config.isInt(name);
      case "isLong":
        return config.isLong(name);
      case "isDouble":
        return config.isDouble(name);
      case "getScalarList":
        result = config.getScalarList(name, (Class<?>) args[1]);
        break;
      case "get":
        return create(config.get(name), applicationType);
      case "getStructured":
        DeclarativeConfigProperties nested = config.getStructured(name);
        result = nested == null ? null : create(nested, applicationType);
        break;
      case "getStructuredList":
        List<DeclarativeConfigProperties> list = config.getStructuredList(name);
        result =
            list == null
                ? null
                : list.stream().map(item -> create(item, applicationType)).collect(toList());
        break;
      default:
        throw new IllegalStateException("Unexpected declarative config method: " + method);
    }
    int defaultIndex = method.getName().equals("getScalarList") ? 2 : 1;
    return result == null && args.length > defaultIndex ? args[defaultIndex] : result;
  }
}
