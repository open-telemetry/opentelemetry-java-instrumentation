/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import static io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0.LifecycleSingletons.serverInstrumenter;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesNoArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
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
 * component. {@code start()} is the call that {@code Catalina#start()} times to produce the "Server
 * startup in [N] milliseconds" log message, {@code stop()} is called by {@code Catalina#stop()},
 * including from its shutdown hook.
 */
public class LifecycleBaseInstrumentation implements TypeInstrumentation {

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

  public static class AdviceScope {
    private final Lifecycle lifecycle;
    private final Instrumenter<Server, Void> instrumenter;
    private final Context context;
    private final Scope scope;

    private AdviceScope(
        Lifecycle lifecycle, Instrumenter<Server, Void> instrumenter, Context context) {
      this.lifecycle = lifecycle;
      this.instrumenter = instrumenter;
      this.context = context;
      this.scope = context.makeCurrent();
    }

    @Nullable
    public static AdviceScope start(Instrumenter<Server, Void> instrumenter, Lifecycle lifecycle) {
      Server server = (Server) lifecycle;
      Context parentContext = Context.current();
      if (!instrumenter.shouldStart(parentContext, server)) {
        return null;
      }
      return new AdviceScope(lifecycle, instrumenter, instrumenter.start(parentContext, server));
    }

    public void end(@Nullable Throwable throwable) {
      scope.close();
      instrumenter.end(context, (Server) lifecycle, null, throwable);
    }
  }

  @SuppressWarnings("unused")
  public static class StartAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(@Advice.This Lifecycle lifecycle) {
      // LifecycleBase#start() is called for every component, only the server is of interest
      // start() is a no-op when the server is already starting or started
      if (!(lifecycle instanceof Server)) {
        return null;
      }
      if (lifecycle.getState().isAvailable()) {
        return null;
      }
      return AdviceScope.start(serverInstrumenter(), lifecycle);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class StopAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(@Advice.This Lifecycle lifecycle) {
      // LifecycleBase#stop() is called for every component, only the server is of interest
      // stop() only does something when the server is started or failed, otherwise it is a no-op
      // (already stopped, never started) or an invalid transition
      if (!(lifecycle instanceof Server)) {
        return null;
      }
      LifecycleState state = lifecycle.getState();
      if (state != LifecycleState.STARTED && state != LifecycleState.FAILED) {
        return null;
      }
      return AdviceScope.start(serverInstrumenter(), lifecycle);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(throwable);
      }
    }
  }
}
