/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import org.apache.catalina.Server;

public final class TomcatLifecycleSingletons {

  private static final Instrumenter<Server, Void> serverStartupInstrumenter =
      createInstrumenter("Tomcat startup");
  private static final Instrumenter<Server, Void> serverShutdownInstrumenter =
      createInstrumenter("Tomcat shutdown");

  private static Instrumenter<Server, Void> createInstrumenter(String spanName) {
    return Instrumenter.<Server, Void>builder(
            GlobalOpenTelemetry.get(), "io.opentelemetry.tomcat-lifecycle-7.0", server -> spanName)
        .buildInstrumenter();
  }

  public static Instrumenter<Server, Void> serverStartupInstrumenter() {
    return serverStartupInstrumenter;
  }

  public static Instrumenter<Server, Void> serverShutdownInstrumenter() {
    return serverShutdownInstrumenter;
  }

  private TomcatLifecycleSingletons() {}
}
