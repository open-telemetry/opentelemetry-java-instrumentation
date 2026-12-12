/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_56.incubator;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_27.ApplicationOpenTelemetry127;
import io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_56.incubator.config.ApplicationConfigProvider156Incubator;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import javax.annotation.Nullable;

public class ApplicationOpenTelemetry156Incubator extends ApplicationOpenTelemetry127
    implements application.io.opentelemetry.api.incubator.ExtendedOpenTelemetry {

  // Accessed with reflection
  @Nullable
  @SuppressWarnings("unused")
  public static final application.io.opentelemetry.api.OpenTelemetry INSTANCE = create();

  private final application.io.opentelemetry.api.incubator.config.ConfigProvider configProvider;

  @Nullable
  private static ApplicationOpenTelemetry156Incubator create() {
    OpenTelemetry openTelemetry = GlobalOpenTelemetry.get();
    Object configProvider = readConfigProvider(openTelemetry);
    if (configProvider != null) {
      return new ApplicationOpenTelemetry156Incubator(configProvider);
    }
    return null;
  }

  @Nullable
  private static Object readConfigProvider(OpenTelemetry openTelemetry) {
    try {
      Class<?> extendedOpenTelemetryClass =
          Class.forName(
              "io.opentelemetry.api.incubator.ExtendedOpenTelemetry",
              false,
              openTelemetry.getClass().getClassLoader());
      if (!extendedOpenTelemetryClass.isInstance(openTelemetry)) {
        return null;
      }
      Method method = extendedOpenTelemetryClass.getMethod("getConfigProvider");
      return method.invoke(openTelemetry);
    } catch (ClassNotFoundException e) {
      return null;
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
      throw new IllegalStateException("Unable to read config provider", e);
    }
  }

  private ApplicationOpenTelemetry156Incubator(Object configProvider) {
    this.configProvider =
        (application.io.opentelemetry.api.incubator.config.ConfigProvider)
            ApplicationConfigProvider156Incubator.create(configProvider);
  }

  @Override
  public application.io.opentelemetry.api.incubator.config.ConfigProvider getConfigProvider() {
    return configProvider;
  }
}
