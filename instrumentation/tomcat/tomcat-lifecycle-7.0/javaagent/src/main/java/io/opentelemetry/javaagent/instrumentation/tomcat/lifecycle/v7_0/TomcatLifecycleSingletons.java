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
import org.apache.catalina.Server;

public final class TomcatLifecycleSingletons {

  /** Maximum time to wait for the telemetry flush when the server has been stopped. */
  public static final Duration FLUSH_TIMEOUT = Duration.ofSeconds(5);

  private static final TomcatContextAttributesExtractor ATTRIBUTES_EXTRACTOR =
      new TomcatContextAttributesExtractor();

  private static final Instrumenter<Server, Void> serverStartupInstrumenter =
      createInstrumenter("Tomcat startup");
  private static final Instrumenter<Server, Void> serverShutdownInstrumenter =
      createInstrumenter("Tomcat shutdown");
  private static final Instrumenter<Context, Void> contextDeployInstrumenter =
      createContextInstrumenterReportingFailedState("Tomcat deploy");
  private static final Instrumenter<Context, Void> contextReloadInstrumenter =
      createContextInstrumenterReportingFailedState("Tomcat reload");
  private static final Instrumenter<Context, Void> contextUndeployInstrumenter =
      createInstrumenter("Tomcat undeploy", ATTRIBUTES_EXTRACTOR);

  // An application that fails to start, for example because of a listener that fails to initialize,
  // does not make Tomcat throw: the context is put in the failed state and stopped to clean up, so
  // check that it is available as well. Tomcat also catches the failures of a reload.
  private static Instrumenter<Context, Void> createContextInstrumenterReportingFailedState(
      String spanName) {
    return TomcatLifecycleSingletons.<Context>instrumenterBuilder(spanName)
        .addAttributesExtractor(ATTRIBUTES_EXTRACTOR)
        .setSpanStatusExtractor((spanStatusBuilder, context, unused, error) -> {
          if (error != null || !context.getState().isAvailable()) {
            spanStatusBuilder.setStatus(StatusCode.ERROR);
          }
        })
        .buildInstrumenter();
  }

  private static <T> Instrumenter<T, Void> createInstrumenter(String spanName) {
    return TomcatLifecycleSingletons.<T>instrumenterBuilder(spanName).buildInstrumenter();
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

  public static Instrumenter<Context, Void> contextReloadInstrumenter() {
    return contextReloadInstrumenter;
  }

  public static Instrumenter<Context, Void> contextUndeployInstrumenter() {
    return contextUndeployInstrumenter;
  }

  private TomcatLifecycleSingletons() {}
}
