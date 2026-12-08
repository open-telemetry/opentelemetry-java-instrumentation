/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import org.apache.catalina.Context;
import org.apache.catalina.Server;

public final class TomcatLifecycleSingletons {

  private static final Instrumenter<Server, Void> serverStartupInstrumenter =
    createInstrumenter("Tomcat startup", Server.class);
  private static final Instrumenter<Server, Void> serverShutdownInstrumenter =
      createInstrumenter("Tomcat shutdown", Server.class);
  private static final Instrumenter<Context, Void> contextDeployInstrumenter =
      createInstrumenter("Tomcat deploy", Context.class);
  private static final Instrumenter<Context, Void> contextUndeployInstrumenter =
      createInstrumenter("Tomcat undeploy", Context.class);

  private static <T> Instrumenter<T, Void> createInstrumenter(String spanName, Class<T> type) {
    return Instrumenter.<T, Void>builder(
            GlobalOpenTelemetry.get(), "io.opentelemetry.tomcat-lifecycle-7.0", T -> spanName)
        .buildInstrumenter();
  }

  public static Instrumenter<Server, Void> serverStartupInstrumenter() {
    return serverStartupInstrumenter;
  }

  public static Instrumenter<Server, Void> serverShutdownInstrumenter() {
    return serverShutdownInstrumenter;
  }

  public static Instrumenter<Context, Void> contextDeployInstrumenter() {
    return contextDeployInstrumenter;
  }

  public static Instrumenter<Context, Void> contextUndeployInstrumenter() {
    return contextUndeployInstrumenter;
  }

  private TomcatLifecycleSingletons() {}
}
