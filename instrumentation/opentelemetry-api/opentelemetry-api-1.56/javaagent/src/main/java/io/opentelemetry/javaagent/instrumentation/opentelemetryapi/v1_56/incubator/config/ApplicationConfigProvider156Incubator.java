/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_56.incubator.config;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

public final class ApplicationConfigProvider156Incubator {

  private ApplicationConfigProvider156Incubator() {}

  public static Object create(Object configProvider) {
    try {
      Class<?> agentConfigProviderType = getAgentConfigProviderType(configProvider);
      Object instrumentationConfig =
          getInstrumentationConfig(configProvider, agentConfigProviderType);
      Class<?> configProviderType =
          application.io.opentelemetry.api.incubator.config.ConfigProvider.class;
      Method getInstrumentationConfig = configProviderType.getMethod("getInstrumentationConfig");
      Class<?> agentConfigPropertiesType =
          agentConfigProviderType.getMethod("getInstrumentationConfig").getReturnType();
      Class<?> applicationConfigPropertiesType = getInstrumentationConfig.getReturnType();
      Object applicationConfig =
          applicationConfigPropertiesType.isInstance(instrumentationConfig)
              ? instrumentationConfig
              : ApplicationDeclarativeConfigProperties156Incubator.create(
                  instrumentationConfig,
                  applicationConfigPropertiesType,
                  agentConfigPropertiesType);
      return Proxy.newProxyInstance(
          configProviderType.getClassLoader(),
          new Class<?>[] {configProviderType},
          new ConfigProviderInvocationHandler(
              configProvider,
              agentConfigProviderType,
              agentConfigPropertiesType,
              applicationConfig));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Unable to create config provider", e);
    }
  }

  private static Class<?> getAgentConfigProviderType(Object configProvider)
      throws ClassNotFoundException {
    return Class.forName(
        "io.opentelemetry.api.incubator.config.ConfigProvider",
        false,
        configProvider.getClass().getClassLoader());
  }

  private static Object getInstrumentationConfig(
      Object configProvider, Class<?> configProviderType) {
    try {
      Method method = configProviderType.getMethod("getInstrumentationConfig");
      return method.invoke(configProvider);
    } catch (InvocationTargetException e) {
      Throwable cause = e.getCause();
      if (cause instanceof RuntimeException) {
        throw (RuntimeException) cause;
      }
      if (cause instanceof Error) {
        throw (Error) cause;
      }
      throw new IllegalStateException(cause);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Unable to read instrumentation config", e);
    }
  }

  private static final class ConfigProviderInvocationHandler implements InvocationHandler {
    private final Object configProvider;
    private final Class<?> agentConfigProviderType;
    private final Class<?> agentConfigPropertiesType;
    private final Object instrumentationConfig;

    private ConfigProviderInvocationHandler(
        Object configProvider,
        Class<?> agentConfigProviderType,
        Class<?> agentConfigPropertiesType,
        Object instrumentationConfig) {
      this.configProvider = configProvider;
      this.agentConfigProviderType = agentConfigProviderType;
      this.agentConfigPropertiesType = agentConfigPropertiesType;
      this.instrumentationConfig = instrumentationConfig;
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
            return "ConfigProvider";
          default:
            throw new IllegalStateException("Unexpected Object method: " + method);
        }
      }
      if (method.getName().equals("getInstrumentationConfig") && method.getParameterCount() == 0) {
        return instrumentationConfig;
      }
      try {
        Object result =
            agentConfigProviderType
                .getMethod(method.getName(), method.getParameterTypes())
                .invoke(configProvider, args);
        if (result != null
            && agentConfigPropertiesType.isInstance(result)
            && !method.getReturnType().isInstance(result)) {
          return ApplicationDeclarativeConfigProperties156Incubator.create(
              result, method.getReturnType(), agentConfigPropertiesType);
        }
        return result;
      } catch (InvocationTargetException e) {
        throw e.getCause();
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException("Unable to invoke config provider method", e);
      }
    }
  }
}
