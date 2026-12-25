/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package jvmbootstraptest;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.lang.instrument.Instrumentation;

public class AgentLoadedChecker {

  public static void main(String[] args) throws Exception {
    Class<?> agentClass =
        Class.forName("io.opentelemetry.javaagent.bootstrap.AgentInitializer", false, null);

    assertThat(agentClass.getClassLoader()).isNull();
    assertThat(agentClass.getMethod("isAgentStarted", boolean.class).invoke(null, true))
        .isEqualTo(true);

    // The application can start even after premain reports an agent startup failure.
    Class<?> global = loadAgentApi("api.GlobalOpenTelemetry");
    Object openTelemetry = global.getMethod("get").invoke(null);
    assertThat(openTelemetry).isNotNull();
    assertThat(
            loadAgentApi("api.OpenTelemetry")
                .getMethod("meterBuilder", String.class)
                .invoke(openTelemetry, "bootstrap-startup-test"))
        .isNotNull();
    assertThat(loadAgentApi("context.Context").getMethod("current").invoke(null)).isNotNull();

    assertThat(
            Class.forName("io.opentelemetry.javaagent.bootstrap.InstrumentationHolder", false, null)
                .getMethod("getInstrumentation")
                .invoke(null))
        .isInstanceOf(Instrumentation.class);
    assertThat(
            Class.forName("io.opentelemetry.javaagent.bootstrap.JavaagentFileHolder", false, null)
                .getMethod("getJavaagentFile")
                .invoke(null))
        .isEqualTo(new File(args[0]));
  }

  private static Class<?> loadAgentApi(String type) throws ClassNotFoundException {
    try {
      return Class.forName(
          "io.opentelemetry.javaagent.shaded.io.opentelemetry." + type, true, null);
    } catch (ClassNotFoundException ignored) {
      return Class.forName("io.opentelemetry." + type, true, null);
    }
  }

  private AgentLoadedChecker() {}
}
