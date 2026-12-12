/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_56.incubator.config;

import io.opentelemetry.api.incubator.config.ConfigProvider;
import io.opentelemetry.api.config.DeclarativeConfigProperties;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

public class ApplicationConfigProvider156Incubator
    implements application.io.opentelemetry.api.incubator.config.ConfigProvider {

  private final application.io.opentelemetry.api.incubator.config.DeclarativeConfigProperties
      declarativeConfigProperties;

  public ApplicationConfigProvider156Incubator(ConfigProvider configProvider) {
    this.declarativeConfigProperties =
        new ApplicationDeclarativeConfigProperties156Incubator(
            getInstrumentationConfig(configProvider));
  }

  private static DeclarativeConfigProperties getInstrumentationConfig(
      ConfigProvider configProvider) {
    try {
      Method method = ConfigProvider.class.getMethod("getInstrumentationConfig");
      return (DeclarativeConfigProperties) method.invoke(configProvider);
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

  @Override
  public application.io.opentelemetry.api.incubator.config.DeclarativeConfigProperties
      getInstrumentationConfig() {
    return declarativeConfigProperties;
  }
}
