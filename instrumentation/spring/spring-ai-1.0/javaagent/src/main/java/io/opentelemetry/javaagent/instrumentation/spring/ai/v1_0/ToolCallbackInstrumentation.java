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
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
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
      private static final String AUGMENTED_TOOL_CALLBACK =
          "org.springframework.ai.tool.augment.AugmentedToolCallback";
      private static final ContextKey<ToolCallback> ACTIVE_TOOL_CALLBACK =
          ContextKey.named("opentelemetry-spring-ai-active-tool-callback");
      private static final ContextKey<String> ACTIVE_TOOL_NAME =
          ContextKey.named("opentelemetry-spring-ai-active-tool-name");
      private static final Logger logger = Logger.getLogger(AdviceScope.class.getName());

      private final Context context;
      private final Scope scope;
      private final SpringAiToolRequest request;

      private AdviceScope(Context context, Scope scope, SpringAiToolRequest request) {
        this.context = context;
        this.scope = scope;
        this.request = request;
      }

      @Nullable
      public static AdviceScope start(ToolCallback toolCallback, @Nullable String toolInput) {
        Context parentContext = Context.current();
        ToolCallback activeCallback = parentContext.get(ACTIVE_TOOL_CALLBACK);
        if (activeCallback == toolCallback) {
          return null;
        }
        try {
          SpringAiToolRequest request = SpringAiToolRequest.create(toolCallback, toolInput);
          if (activeCallback != null
              && isForwardedSameTool(
                  activeCallback, parentContext.get(ACTIVE_TOOL_NAME), request.toolName())) {
            return null;
          }
          if (!toolInstrumenter().shouldStart(parentContext, request)) {
            return null;
          }
          Context context =
              toolInstrumenter()
                  .start(parentContext, request)
                  .with(ACTIVE_TOOL_CALLBACK, toolCallback);
          if (request.toolName() != null) {
            context = context.with(ACTIVE_TOOL_NAME, request.toolName());
          }
          return new AdviceScope(context, context.makeCurrent(), request);
        } catch (Throwable t) {
          logger.log(FINE, "Failed to start Spring AI tool execution span", t);
          return null;
        }
      }

      public void end(@Nullable String response, @Nullable Throwable throwable) {
        scope.close();
        toolInstrumenter().end(context, request, response, throwable);
      }

      private static boolean isForwardedSameTool(
          ToolCallback activeCallback,
          @Nullable String activeToolName,
          @Nullable String currentToolName) {
        return activeToolName != null
            && activeToolName.equals(currentToolName)
            && isForwardingCallback(activeCallback);
      }

      private static boolean isForwardingCallback(ToolCallback callback) {
        for (Class<?> type = callback.getClass(); type != null; type = type.getSuperclass()) {
          if (AUGMENTED_TOOL_CALLBACK.equals(type.getName())) {
            return true;
          }
        }
        return false;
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
