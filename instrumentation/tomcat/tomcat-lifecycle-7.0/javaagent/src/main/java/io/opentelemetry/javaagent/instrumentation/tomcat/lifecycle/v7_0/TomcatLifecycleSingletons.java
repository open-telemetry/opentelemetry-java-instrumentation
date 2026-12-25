/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import java.time.Duration;
import java.util.function.Predicate;
import org.apache.catalina.Context;
import org.apache.catalina.Host;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.Server;

public final class TomcatLifecycleSingletons {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.tomcat-lifecycle-7.0";

  /** Maximum time to wait for the telemetry flush when the server has been stopped. */
  public static final Duration FLUSH_TIMEOUT = Duration.ofSeconds(5);

  private static final boolean CAPTURE_EXPERIMENTAL_SPAN_ATTRIBUTES =
      DeclarativeConfigUtil.getInstrumentationConfig(GlobalOpenTelemetry.get(), "tomcat_lifecycle")
          .getBoolean("experimental_span_attributes/development", false);

  private static final TomcatContextAttributesExtractor ATTRIBUTES_EXTRACTOR =
      new TomcatContextAttributesExtractor();

  private static final Instrumenter<Server, Void> serverStartupInstrumenter =
      createServerInstrumenter("Tomcat startup");
  private static final Instrumenter<Server, Void> serverShutdownInstrumenter =
      createServerInstrumenter("Tomcat shutdown");
  private static final Instrumenter<Context, Void> contextDeployInstrumenter =
      // an application that fails to start, for example because of a listener that fails to
      // initialize, does not make Tomcat throw: the context is put in the failed state and stopped
      // to clean up, so check that it is available as well
      createContextInstrumenter("Tomcat deploy", context -> !context.getState().isAvailable());
  private static final Instrumenter<Context, Void> contextUndeployInstrumenter =
      // a context that has been stopped is not available: only the failed state is an error
      createContextInstrumenter(
          "Tomcat undeploy", context -> context.getState() == LifecycleState.FAILED);

  /**
   * Creates an instrumenter for server startup/shutdown
   *
   * @param spanName span name
   * @return instrumenter
   */
  private static Instrumenter<Server, Void> createServerInstrumenter(String spanName) {
    return Instrumenter.<Server, Void>builder(
            GlobalOpenTelemetry.get(), INSTRUMENTATION_NAME, request -> spanName)
        .setSpanStatusExtractor((spanStatusBuilder, server, unused, error) -> {
          // A failing lifecycle listener does not always make start() or stop() throw: Tomcat
          // can be configured to log the failure and to return with the server in the failed state.
          if (error != null || server.getState() == LifecycleState.FAILED) {
            spanStatusBuilder.setStatus(StatusCode.ERROR);
          }
        })
        .buildInstrumenter();
  }

  /**
   * Creates an instrumenter for deploy/undeploy of a context
   *
   * @param spanName span name
   * @param failed a predicate to determine if the lifecycle has failed
   * @return instrumenter
   */
  private static Instrumenter<Context, Void> createContextInstrumenter(
      String spanName, Predicate<Context> failed) {
    InstrumenterBuilder<Context, Void> builder =
        Instrumenter.<Context, Void>builder(
            GlobalOpenTelemetry.get(), INSTRUMENTATION_NAME, request -> spanName);
    if (CAPTURE_EXPERIMENTAL_SPAN_ATTRIBUTES) {
      builder.addAttributesExtractor(ATTRIBUTES_EXTRACTOR);
    }
    return builder
        .setSpanStatusExtractor((spanStatusBuilder, context, unused, error) -> {
          if (error != null || failed.test(context)) {
            spanStatusBuilder.setStatus(StatusCode.ERROR);
          }
        })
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

  // a context that is not deployed in a host, for example a nested one, is not an application
  public static boolean isApplication(Lifecycle lifecycle) {
    return lifecycle instanceof Context && ((Context) lifecycle).getParent() instanceof Host;
  }

  private TomcatLifecycleSingletons() {}
}
