/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import static io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0.TomcatLifecycleSingletons.FLUSH_TIMEOUT;
import static io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0.TomcatLifecycleSingletons.contextDeployInstrumenter;
import static io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0.TomcatLifecycleSingletons.contextUndeployInstrumenter;
import static io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0.TomcatLifecycleSingletons.serverShutdownInstrumenter;
import static io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0.TomcatLifecycleSingletons.serverStartupInstrumenter;
import static java.util.concurrent.TimeUnit.NANOSECONDS;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesNoArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.javaagent.bootstrap.OpenTelemetrySdkAccess;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.Server;

/**
 * Instruments {@code LifecycleBase#start()} and {@code LifecycleBase#stop()} of the {@link Server}
 * and of the web applications ({@link org.apache.catalina.Context}) deployed in a host. Every way
 * to start or stop an application goes through them: automatic deployment, the manager application,
 * embedded Tomcat and the shutdown of the server. A reload is reported as an undeploy followed by a
 * deploy.
 */
public class TomcatLifecycleInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.apache.catalina.util.LifecycleBase");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isPublic().and(named("start")).and(takesNoArguments()),
        getClass().getName() + "$StartAdvice");
    transformer.applyAdviceToMethod(
        isPublic().and(named("stop")).and(takesNoArguments()),
        getClass().getName() + "$StopAdvice");
  }

  public static class AdviceScope<T extends Lifecycle> {
    private final T lifecycle;
    private final Instrumenter<T, Void> instrumenter;
    private final Context context;
    private final Scope scope;

    private AdviceScope(T lifecycle, Instrumenter<T, Void> instrumenter, Context context) {
      this.lifecycle = lifecycle;
      this.instrumenter = instrumenter;
      this.context = context;
      this.scope = context.makeCurrent();
    }

    @Nullable
    public static <T extends Lifecycle> AdviceScope<T> start(
        Instrumenter<T, Void> instrumenter, T lifecycle) {
      Context parentContext = Context.current();
      if (!instrumenter.shouldStart(parentContext, lifecycle)) {
        return null;
      }
      return new AdviceScope<>(
          lifecycle, instrumenter, instrumenter.start(parentContext, lifecycle));
    }

    public void end(@Nullable Throwable throwable) {
      scope.close();
      instrumenter.end(context, lifecycle, null, throwable);
    }
  }

  @SuppressWarnings("unused")
  public static class StartAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope<?> onEnter(@Advice.This Lifecycle lifecycle) {
      // Tomcat ignores start() when the component is already starting or started, STARTING_PREP is
      // not "available" but is reached from the BEFORE_START_EVENT listeners of the same start()
      LifecycleState state = lifecycle.getState();
      if (state.isAvailable() || state == LifecycleState.STARTING_PREP) {
        return null;
      }
      if (lifecycle instanceof Server) {
        return AdviceScope.start(serverStartupInstrumenter(), (Server) lifecycle);
      }
      if (TomcatLifecycleSingletons.isApplication(lifecycle)) {
        return AdviceScope.start(
            contextDeployInstrumenter(), (org.apache.catalina.Context) lifecycle);
      }
      return null;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope<?> adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class StopAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope<?> onEnter(@Advice.This Lifecycle lifecycle) {
      // Tomcat ignores stop() unless the component is started, or failed to start
      LifecycleState state = lifecycle.getState();
      if (lifecycle instanceof Server
          && (state == LifecycleState.STARTED || state == LifecycleState.FAILED)) {
        return AdviceScope.start(serverShutdownInstrumenter(), (Server) lifecycle);
      }
      // an application that failed to start is stopped by Tomcat to clean up, as part of the
      // failed deploy: it is not an undeploy
      if (state == LifecycleState.STARTED && TomcatLifecycleSingletons.isApplication(lifecycle)) {
        return AdviceScope.start(
            contextUndeployInstrumenter(), (org.apache.catalina.Context) lifecycle);
      }
      return null;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This Lifecycle lifecycle,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope<?> adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(throwable);
        if (lifecycle instanceof Server) {
          // Tomcat is typically stopped from a JVM shutdown hook that runs concurrently with the
          // shutdown hook of the SDK, which drops spans ended after its shutdown has started. Flush
          // here so that the shutdown and undeploy spans are exported while the SDK is still
          // running. This is a 'best effort' flush: if the SDK shutdown hook has already started,
          // this flush will not succeed in exporting the spans.
          OpenTelemetrySdkAccess.forceFlush(FLUSH_TIMEOUT.toNanos(), NANOSECONDS);
        }
      }
    }
  }
}
