/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import static io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0.TomcatLifecycleSingletons.contextDeployInstrumenter;
import static io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0.TomcatLifecycleSingletons.contextUndeployInstrumenter;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.catalina.Container;
import org.apache.catalina.Context;
import org.apache.catalina.Host;
import org.apache.catalina.LifecycleState;
import org.apache.catalina.core.ContainerBase;

/**
 * Instruments {@code ContainerBase#addChild(Container)} and {@code
 * ContainerBase#removeChild(Container)} when a {@link Context} is added to or removed from a {@link
 * Host}. This is the common path for all the ways to deploy or undeploy an application: automatic
 * deployment, the manager application and embedded Tomcat.
 */
public class TomcatContainerInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.apache.catalina.core.ContainerBase");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isPublic()
            .and(named("addChild"))
            .and(takesArguments(1))
            .and(takesArgument(0, named("org.apache.catalina.Container"))),
        getClass().getName() + "$AddChildAdvice");
    transformer.applyAdviceToMethod(
        isPublic()
            .and(named("removeChild"))
            .and(takesArguments(1))
            .and(takesArgument(0, named("org.apache.catalina.Container"))),
        getClass().getName() + "$RemoveChildAdvice");
  }

  public static class AdviceScope {
    private final Instrumenter<Context, Void> instrumenter;
    private final Context tomcatContext;
    private final io.opentelemetry.context.Context context;
    private final Scope scope;
    private final CallDepth callDepth;

    private AdviceScope(
        Instrumenter<Context, Void> instrumenter,
        Context tomcatContext,
        io.opentelemetry.context.Context context,
        CallDepth callDepth) {
      this.instrumenter = instrumenter;
      this.tomcatContext = tomcatContext;
      this.context = context;
      this.callDepth = callDepth;
      this.scope = context.makeCurrent();
    }

    /**
     * Starts a span for the context, unless this is a nested call of the same advice on the same
     * thread. The call depth is incremented here, and decremented either here when no span is
     * started or when the span ends.
     */
    @Nullable
    public static AdviceScope start(
        Instrumenter<Context, Void> instrumenter, Container child, CallDepth callDepth) {

      // We need to prevent nested calls with call depth, for example with the known scenario:
      // Container#destroy() called by removeChild() calls removeChild() for the same context

      if (callDepth.getAndIncrement() > 0) {
        callDepth.decrementAndGet();
        return null;
      }
      Context tomcatContext = (Context) child;
      io.opentelemetry.context.Context parentContext = io.opentelemetry.context.Context.current();
      if (!instrumenter.shouldStart(parentContext, tomcatContext)) {
        callDepth.decrementAndGet();
        return null;
      }
      return new AdviceScope(
          instrumenter, tomcatContext, instrumenter.start(parentContext, tomcatContext), callDepth);
    }

    public void end(@Nullable Throwable throwable) {
      scope.close();
      callDepth.decrementAndGet();
      instrumenter.end(context, tomcatContext, null, throwable);
    }

    /**
     * Records the failure of a nested {@code stop()} or {@code destroy()} of a context on the
     * undeploy span of the {@code removeChild} call that owns it. Tomcat catches and logs those
     * failures when removing a context from its host, so they never reach the advice of {@code
     * removeChild}.
     */
    public static void recordNestedFailure(Object lifecycle, Throwable throwable) {
      if (!(lifecycle instanceof Context)) {
        return;
      }
      CallDepth callDepth = CallDepth.forClass(RemoveChildAdvice.class);
      // peek at the call depth to know whether this call is part of a reported removal
      boolean inRemoval = callDepth.getAndIncrement() > 0;
      callDepth.decrementAndGet();
      if (inRemoval) {
        Span span = Span.current();
        span.recordException(throwable);
        span.setStatus(StatusCode.ERROR);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class AddChildAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.This ContainerBase parent, @Advice.Argument(0) Container child) {
      if (!(parent instanceof Host) || !(child instanceof Context)) {
        return null;
      }
      // the host only starts the context when it is available or starting, otherwise the context
      // is just registered and started later with the host
      LifecycleState state = parent.getState();
      if (!parent.getStartChildren()
          || !(state.isAvailable() || state == LifecycleState.STARTING_PREP)) {
        return null;
      }
      return AdviceScope.start(
          contextDeployInstrumenter(), child, CallDepth.forClass(AddChildAdvice.class));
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
  public static class RemoveChildAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.This ContainerBase parent, @Advice.Argument(0) Container child) {
      if (!(parent instanceof Host) || !(child instanceof Context)) {
        return null;
      }
      // removeChild is also called for every context when the host is destroyed with the server,
      // only report the removal of a context from a running host
      if (!parent.getState().isAvailable()) {
        return null;
      }
      // a context that is stopping, stopped or destroyed has been reported as an undeploy when it
      // was stopped, for example by the Tomcat manager application which stops a context before
      // removing it, and removing it destroys it, which removes it again
      LifecycleState childState = child.getState();
      if (childState != LifecycleState.NEW
          && childState != LifecycleState.INITIALIZED
          && childState != LifecycleState.STARTING_PREP
          && childState != LifecycleState.STARTING
          && childState != LifecycleState.STARTED) {
        return null;
      }
      return AdviceScope.start(
          contextUndeployInstrumenter(), child, CallDepth.forClass(RemoveChildAdvice.class));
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
