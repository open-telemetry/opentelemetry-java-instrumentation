/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_56.incubator.config;

import io.opentelemetry.api.config.DeclarativeConfigProperties;
import io.opentelemetry.api.incubator.config.ConfigProvider;
import java.lang.reflect.Proxy;

public final class ApplicationConfigProvider156Incubator {

  private ApplicationConfigProvider156Incubator() {}

  public static Object create(ConfigProvider configProvider) {
    Class<?> configProviderType =
        application.io.opentelemetry.api.incubator.config.ConfigProvider.class;
    return Proxy.newProxyInstance(
        configProviderType.getClassLoader(),
        new Class<?>[] {configProviderType},
        (proxy, method, args) -> {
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
          DeclarativeConfigProperties config;
          switch (method.getName()) {
            case "getInstrumentationConfig":
              config =
                  method.getParameterCount() == 0
                      ? configProvider.getInstrumentationConfig()
                      : configProvider.getInstrumentationConfig((String) args[0]);
              break;
            case "getGeneralInstrumentationConfig":
              config = configProvider.getGeneralInstrumentationConfig();
              break;
            default:
              throw new IllegalStateException("Unexpected config provider method: " + method);
          }
          return ApplicationDeclarativeConfigProperties156Incubator.create(
              config, method.getReturnType());
        });
  }
}
