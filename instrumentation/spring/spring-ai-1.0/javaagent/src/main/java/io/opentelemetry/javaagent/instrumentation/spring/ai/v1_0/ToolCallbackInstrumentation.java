/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0.SpringAiSingletons.toolInstrumenter;
import static java.util.logging.Level.FINE;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.springframework.ai.tool.ToolCallback;

class ToolCallbackInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("org.springframework.ai.tool.ToolCallback");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("org.springframework.ai.tool.ToolCallback"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("call")
            .and(takesArguments(1))
            .and(takesArgument(0, String.class))
            .and(returns(String.class)),
        getClass().getName() + "$CallAdvice");
    transformer.applyAdviceToMethod(
        named("call")
            .and(takesArguments(2))
            .and(takesArgument(0, String.class))
            .and(takesArgument(1, named("org.springframework.ai.chat.model.ToolContext")))
            .and(returns(String.class)),
        getClass().getName() + "$CallWithContextAdvice");
  }

  @SuppressWarnings("unused")
  public static class CallAdvice {

    public static class AdviceScope {
      private static final Logger logger = Logger.getLogger(AdviceScope.class.getName());

      private final CallDepth callDepth;
      @Nullable private final Context context;
      @Nullable private final Scope scope;
      @Nullable private final SpringAiToolRequest request;

      private AdviceScope(
          CallDepth callDepth,
          @Nullable Context context,
          @Nullable Scope scope,
          @Nullable SpringAiToolRequest request) {
        this.callDepth = callDepth;
        this.context = context;
        this.scope = scope;
        this.request = request;
      }

      @Nullable
      public static AdviceScope start(ToolCallback toolCallback, @Nullable String toolInput) {
        CallDepth callDepth = CallDepth.forClass(ToolCallback.class);
        if (callDepth.getAndIncrement() > 0) {
          return new AdviceScope(callDepth, null, null, null);
        }
        try {
          SpringAiToolRequest request = SpringAiToolRequest.create(toolCallback, toolInput);
          Context parentContext = Context.current();
          if (!toolInstrumenter().shouldStart(parentContext, request)) {
            return new AdviceScope(callDepth, null, null, null);
          }
          Context context = toolInstrumenter().start(parentContext, request);
          return new AdviceScope(callDepth, context, context.makeCurrent(), request);
        } catch (Throwable t) {
          callDepth.decrementAndGet();
          logger.log(FINE, "Failed to start Spring AI tool execution span", t);
          return null;
        }
      }

      public void end(@Nullable String response, @Nullable Throwable throwable) {
        if (scope != null) {
          scope.close();
        }
        if (callDepth.decrementAndGet() > 0) {
          return;
        }
        if (context != null && request != null) {
          toolInstrumenter().end(context, request, response, throwable);
        }
      }
    }

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.This ToolCallback toolCallback, @Advice.Argument(0) @Nullable String toolInput) {
      return AdviceScope.start(toolCallback, toolInput);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Return @Nullable String response,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(response, throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class CallWithContextAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static CallAdvice.AdviceScope onEnter(
        @Advice.This ToolCallback toolCallback, @Advice.Argument(0) @Nullable String toolInput) {
      return CallAdvice.AdviceScope.start(toolCallback, toolInput);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Return @Nullable String response,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable CallAdvice.AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(response, throwable);
      }
    }
  }
}
