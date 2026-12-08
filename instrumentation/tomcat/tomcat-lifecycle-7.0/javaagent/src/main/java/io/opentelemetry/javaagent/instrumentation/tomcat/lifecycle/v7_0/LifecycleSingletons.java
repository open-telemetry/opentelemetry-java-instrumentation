/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.Server;

public final class LifecycleSingletons {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.tomcat-lifecycle-7.0";

  private static final Instrumenter<Server, Void> serverInstrumenter;

  static {
    serverInstrumenter =
        Instrumenter.<Server, Void>builder(
                GlobalOpenTelemetry.get(),
                INSTRUMENTATION_NAME,
                server ->
                    server.getState() != LifecycleState.STARTED
                        ? "Tomcat startup"
                        : "Tomcat shutdown")
            .buildInstrumenter();
  }

  public static Instrumenter<Server, Void> serverInstrumenter() {
    return serverInstrumenter;
  }

  private LifecycleSingletons() {}
}
