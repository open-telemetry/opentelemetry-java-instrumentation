/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_56.incubator;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.incubator.ExtendedOpenTelemetry;
import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class ExtendedOpenTelemetryTest {
  @RegisterExtension
  static final AgentInstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void configTypePredicates() throws Exception {
    OpenTelemetry openTelemetry = GlobalOpenTelemetry.get();
    assertThat(openTelemetry).isInstanceOf(ExtendedOpenTelemetry.class);
    Object configProvider = ((ExtendedOpenTelemetry) openTelemetry).getConfigProvider();
    Object instrumentationConfig = invoke(configProvider, "getInstrumentationConfig");
    Object javaConfig = invoke(instrumentationConfig, "getStructured", "java");
    Object foo = invoke(javaConfig, "getStructured", "foo");

    assertThat(invoke(foo, "isString", "bar")).isEqualTo(true);
    assertThat(invoke(foo, "isBoolean", "bool")).isEqualTo(true);
    assertThat(invoke(foo, "isInt", "int")).isEqualTo(true);
    assertThat(invoke(foo, "isLong", "long")).isEqualTo(true);
    assertThat(invoke(foo, "isDouble", "double")).isEqualTo(true);
  }

  private static Object invoke(Object target, String methodName, Object... arguments)
      throws Exception {
    Class<?>[] parameterTypes = new Class<?>[arguments.length];
    for (int i = 0; i < arguments.length; i++) {
      parameterTypes[i] = String.class;
    }
    Method method = target.getClass().getMethod(methodName, parameterTypes);
    return method.invoke(target, arguments);
  }
}
