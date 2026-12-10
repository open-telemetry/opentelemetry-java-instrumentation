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
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.bootstrap.OpenTelemetrySdkAccess;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.catalina.Container;
import org.apache.catalina.Host;
import org.apache.catalina.Lifecycle;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.Server;

/**
 * Instruments {@code LifecycleBase#start()} and {@code LifecycleBase#stop()} of the {@link Server}
 * component. {@code start()} is the call that {@code Catalina#start()} times to produce the "Server
 * startup in [N] milliseconds" log message, {@code stop()} is called by {@code Catalina#stop()},
 * including from its shutdown hook.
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
        isPublic().and(named("start")).and(takesNoArguments()),
        getClass().getName() + "$ContextStartAdvice");
    transformer.applyAdviceToMethod(
        isPublic().and(named("stop")).and(takesNoArguments()),
        getClass().getName() + "$StopAdvice");
    transformer.applyAdviceToMethod(
        isPublic().and(named("stop")).and(takesNoArguments()),
        getClass().getName() + "$ContextStopAdvice");
    transformer.applyAdviceToMethod(
        isPublic().and(named("destroy")).and(takesNoArguments()),
        getClass().getName() + "$ContextDestroyAdvice");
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
    public static AdviceScope<Server> onEnter(@Advice.This Lifecycle lifecycle) {
      if (!(lifecycle instanceof Server)) {
        return null;
      }
      LifecycleState state = lifecycle.getState();
      // Tomcat ignores start() when the server is already starting or started, STARTING_PREP is
      // not "available" but is reached from the BEFORE_START_EVENT listeners of the same start().
      if (state.isAvailable() || state == LifecycleState.STARTING_PREP) {
        return null;
      }
      return AdviceScope.start(serverStartupInstrumenter(), (Server) lifecycle);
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
    public static AdviceScope<Server> onEnter(@Advice.This Lifecycle lifecycle) {
      if (!(lifecycle instanceof Server)) {
        return null;
      }
      LifecycleState state = lifecycle.getState();
      if (state != LifecycleState.STARTED && state != LifecycleState.FAILED) {
        return null;
      }
      return AdviceScope.start(serverShutdownInstrumenter(), (Server) lifecycle);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope<?> adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(throwable);
        // Tomcat is typically stopped from a JVM shutdown hook that runs concurrently with the
        // shutdown hook of the SDK, which drops spans ended after its shutdown has started. Flush
        // here so that the shutdown and undeploy spans are exported while the SDK is still running.
        OpenTelemetrySdkAccess.forceFlush(FLUSH_TIMEOUT.toNanos(), NANOSECONDS);
      }
    }
  }

  /**
   * Reports the start of a web application as a deploy when it is started without {@code addChild}
   * being called, so {@code TomcatContainerInstrumentation} does not report it: because its host is
   * starting, for example with embedded Tomcat where applications are registered before the server
   * is started, or when an application that is registered but stopped is started on a running host,
   * for example by the Tomcat manager application.
   */
  @SuppressWarnings("unused")
  public static class ContextStartAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static TomcatContainerInstrumentation.AdviceScope onEnter(
        @Advice.This Lifecycle lifecycle) {
      if (!(lifecycle instanceof org.apache.catalina.Context)) {
        return null;
      }
      org.apache.catalina.Context context = (org.apache.catalina.Context) lifecycle;
      if (context.getState().isAvailable()) {
        return null;
      }
      Container parent = context.getParent();
      if (!(parent instanceof Host)) {
        return null;
      }
      // children are started while the host is in the STARTING_PREP state, a context that is
      // registered but not started is started directly when the host is running, for example by
      // the Tomcat manager application
      LifecycleState hostState = parent.getState();
      if (hostState != LifecycleState.STARTING_PREP && !hostState.isAvailable()) {
        return null;
      }
      // a reload stops the context and starts it again, this is not a deploy
      if (context.getPaused()) {
        return null;
      }
      // shares the call depth with the addChild instrumentation, which reports the same deployment
      // when the context is added to a host that is already starting
      return TomcatContainerInstrumentation.AdviceScope.start(
          contextDeployInstrumenter(),
          context,
          CallDepth.forClass(TomcatContainerInstrumentation.AddChildAdvice.class));
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable TomcatContainerInstrumentation.AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(throwable);
      }
    }
  }

  /**
   * Reports the stop of a web application as an undeploy, which includes the shutdown of the
   * application. A context is stopped without being removed from its host when the host is
   * stopping, for example on server shutdown, and by the Tomcat manager application which stops a
   * context before removing it. When the context is stopped by {@code ContainerBase#removeChild},
   * {@code TomcatContainerInstrumentation} reports the removal instead.
   */
  @SuppressWarnings("unused")
  public static class ContextStopAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static TomcatContainerInstrumentation.AdviceScope onEnter(
        @Advice.This Lifecycle lifecycle) {
      if (!(lifecycle instanceof org.apache.catalina.Context)) {
        return null;
      }
      org.apache.catalina.Context context = (org.apache.catalina.Context) lifecycle;
      LifecycleState state = context.getState();
      if (state != LifecycleState.STARTED && state != LifecycleState.FAILED) {
        return null;
      }
      if (!(context.getParent() instanceof Host)) {
        return null;
      }
      // a reload stops the context and starts it again, this is not an undeploy
      if (context.getPaused()) {
        return null;
      }
      // when a context fails to start, Tomcat stops it to clean up as part of the deployment
      CallDepth deployCallDepth =
          CallDepth.forClass(TomcatContainerInstrumentation.AddChildAdvice.class);
      boolean inDeploy = deployCallDepth.getAndIncrement() > 0;
      deployCallDepth.decrementAndGet();
      if (inDeploy) {
        return null;
      }
      // shares the call depth with the removeChild instrumentation, which reports the same undeploy
      // when the context is stopped by the host while removing it
      return TomcatContainerInstrumentation.AdviceScope.start(
          contextUndeployInstrumenter(),
          context,
          CallDepth.forClass(TomcatContainerInstrumentation.RemoveChildAdvice.class));
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This Lifecycle lifecycle,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable TomcatContainerInstrumentation.AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(throwable);
      } else if (throwable != null) {
        // the context is stopped while it is removed from its host, which swallows the failure
        TomcatContainerInstrumentation.AdviceScope.recordNestedFailure(lifecycle, throwable);
      }
    }
  }

  /**
   * Records the failure of {@code destroy()} of a context that is being removed from its host,
   * Tomcat catches and logs it.
   */
  @SuppressWarnings("unused")
  public static class ContextDestroyAdvice {

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This Lifecycle lifecycle, @Advice.Thrown @Nullable Throwable throwable) {
      if (throwable != null) {
        TomcatContainerInstrumentation.AdviceScope.recordNestedFailure(lifecycle, throwable);
      }
    }
  }
}
