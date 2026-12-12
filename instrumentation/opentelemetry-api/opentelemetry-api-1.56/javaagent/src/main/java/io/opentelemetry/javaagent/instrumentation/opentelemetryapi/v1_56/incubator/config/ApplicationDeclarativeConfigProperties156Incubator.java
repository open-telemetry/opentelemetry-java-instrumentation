/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_56.incubator.config;

import static java.util.stream.Collectors.toList;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;

final class ApplicationDeclarativeConfigProperties156Incubator {

  private ApplicationDeclarativeConfigProperties156Incubator() {}

  static Object create(
      Object instrumentationConfig,
      Class<?> applicationConfigPropertiesType,
      Class<?> agentConfigPropertiesType) {
    return Proxy.newProxyInstance(
        applicationConfigPropertiesType.getClassLoader(),
        new Class<?>[] {applicationConfigPropertiesType},
        new ConfigPropertiesInvocationHandler(
            instrumentationConfig, applicationConfigPropertiesType, agentConfigPropertiesType));
  }

  private static final class ConfigPropertiesInvocationHandler implements InvocationHandler {
    private final Object instrumentationConfig;
    private final Class<?> applicationConfigPropertiesType;
    private final Class<?> agentConfigPropertiesType;

    private ConfigPropertiesInvocationHandler(
        Object instrumentationConfig,
        Class<?> applicationConfigPropertiesType,
        Class<?> agentConfigPropertiesType) {
      this.instrumentationConfig = instrumentationConfig;
      this.applicationConfigPropertiesType = applicationConfigPropertiesType;
      this.agentConfigPropertiesType = agentConfigPropertiesType;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
      if (method.getDeclaringClass() == Object.class) {
        switch (method.getName()) {
          case "equals":
            return proxy == args[0];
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
      try {
        if (args != null
            && args.length == 2
            && (method.getName().equals("getStructured")
                || method.getName().equals("getStructuredList"))) {
          Method singleArgumentMethod =
              applicationConfigPropertiesType.getMethod(method.getName(), String.class);
          Object result = invoke(proxy, singleArgumentMethod, new Object[] {args[0]});
          return result == null ? args[1] : result;
        }
        Method agentMethod =
            agentConfigPropertiesType.getMethod(method.getName(), method.getParameterTypes());
        Object result = agentMethod.invoke(instrumentationConfig, args);
        if (result == null) {
          return null;
        }
        if (method.getName().equals("getStructuredList")) {
          return ((List<?>) result)
              .stream()
                  .map(config ->
                      create(config, applicationConfigPropertiesType, agentConfigPropertiesType))
                  .collect(toList());
        }
        if (agentConfigPropertiesType.isInstance(result)
            && !method.getReturnType().isInstance(result)) {
          return create(result, method.getReturnType(), agentConfigPropertiesType);
        }
        return result;
      } catch (InvocationTargetException e) {
        throw e.getCause();
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException("Unable to read declarative config properties", e);
      }
    }
  }
}
