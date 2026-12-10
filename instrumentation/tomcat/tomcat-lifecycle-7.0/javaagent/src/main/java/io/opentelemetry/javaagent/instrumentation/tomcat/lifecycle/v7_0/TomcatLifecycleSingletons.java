/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import java.time.Duration;
import org.apache.catalina.Context;
import org.apache.catalina.Host;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.Server;

public final class TomcatLifecycleSingletons {

  /** Maximum time to wait for the telemetry flush when the server has been stopped. */
  public static final Duration FLUSH_TIMEOUT = Duration.ofSeconds(5);

  private static final TomcatContextAttributesExtractor ATTRIBUTES_EXTRACTOR =
      new TomcatContextAttributesExtractor();

  private static final Instrumenter<Server, Void> serverStartupInstrumenter =
      createServerInstrumenter("Tomcat startup");
  private static final Instrumenter<Server, Void> serverShutdownInstrumenter =
      createServerInstrumenter("Tomcat shutdown");
  private static final Instrumenter<Context, Void> contextDeployInstrumenter =
      TomcatLifecycleSingletons.<Context>instrumenterBuilder("Tomcat deploy")
          .addAttributesExtractor(ATTRIBUTES_EXTRACTOR)
          .setSpanStatusExtractor((spanStatusBuilder, context, unused, error) -> {
            // an application that fails to start, for example because of a listener that fails
            // to initialize, does not make Tomcat throw: the context is put in the failed state
            // and stopped to clean up, so check that it is available as well
            if (error != null || !context.getState().isAvailable()) {
              spanStatusBuilder.setStatus(StatusCode.ERROR);
            }
          })
          .buildInstrumenter();
  private static final Instrumenter<Context, Void> contextUndeployInstrumenter =
      createInstrumenter("Tomcat undeploy", ATTRIBUTES_EXTRACTOR);

  // A failing lifecycle listener does not always make start() or stop() throw: Tomcat can be
  // configured to log the failure and to return with the server in the failed state.
  private static Instrumenter<Server, Void> createServerInstrumenter(String spanName) {
    return TomcatLifecycleSingletons.<Server>instrumenterBuilder(spanName)
        .setSpanStatusExtractor((spanStatusBuilder, server, unused, error) -> {
          if (error != null || server.getState() == LifecycleState.FAILED) {
            spanStatusBuilder.setStatus(StatusCode.ERROR);
          }
        })
        .buildInstrumenter();
  }

  private static <T> Instrumenter<T, Void> createInstrumenter(
      String spanName, AttributesExtractor<T, Void> attributesExtractor) {
    return TomcatLifecycleSingletons.<T>instrumenterBuilder(spanName)
        .addAttributesExtractor(attributesExtractor)
        .buildInstrumenter();
  }

  private static <T> InstrumenterBuilder<T, Void> instrumenterBuilder(String spanName) {
    return Instrumenter.<T, Void>builder(
        GlobalOpenTelemetry.get(), "io.opentelemetry.tomcat-lifecycle-7.0", request -> spanName);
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

  // a context that is not deployed in a host, for example a nested one, is not an application
  public static boolean isApplication(Lifecycle lifecycle) {
    return lifecycle instanceof Context && ((Context) lifecycle).getParent() instanceof Host;
  }

  private TomcatLifecycleSingletons() {}
}
