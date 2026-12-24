/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static io.opentelemetry.semconv.incubating.GenAiIncubatingAttributes.GEN_AI_REQUEST_TOP_K;
import static java.util.logging.Level.FINE;
import static net.bytebuddy.matcher.ElementMatchers.is;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.returns;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Optional;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class AnthropicChatModelInstrumentation implements TypeInstrumentation {
  private static final String REQUEST_V1 =
      "org.springframework.ai.anthropic.api.AnthropicApi$ChatCompletionRequest";
  private static final String REQUEST_V2 = "com.anthropic.models.messages.MessageCreateParams";

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.springframework.ai.anthropic.AnthropicChatModel");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("createRequest")
            .and(
                takesArguments(
                    named("org.springframework.ai.chat.prompt.Prompt"), is(boolean.class)))
            .and(returns(namedOneOf(REQUEST_V1, REQUEST_V2))),
        getClass().getName() + "$CreateRequestAdvice");
  }

  @SuppressWarnings("unused")
  public static class CreateRequestAdvice {
    private static final Logger logger = Logger.getLogger(CreateRequestAdvice.class.getName());
    private static final ClassValue<MethodHandle> topKAccessors =
        new ClassValue<>() {
          @Override
          @Nullable
          protected MethodHandle computeValue(Class<?> requestType) {
            Class<?> returnType =
                requestType.getName().equals(REQUEST_V1) ? Integer.class : Optional.class;
            try {
              return MethodHandles.publicLookup()
                  .findVirtual(requestType, "topK", MethodType.methodType(returnType));
            } catch (NoSuchMethodException ignored) {
              // Newer Anthropic SDKs have no topK accessor.
              return null;
            } catch (IllegalAccessException e) {
              logger.log(FINE, "Cannot access Anthropic request topK", e);
              return null;
            }
          }
        };

    @SuppressWarnings("deprecation") // using deprecated semconv
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This Object chatModel,
        @Advice.Argument(1) boolean streaming,
        @Advice.Return Object request) {
      try {
        Span span = SpringAiRequest.spanForInitialProviderRequest(chatModel, streaming);
        if (span == null) {
          return;
        }
        MethodHandle topKAccessor = topKAccessors.get(request.getClass());
        if (topKAccessor == null) {
          return;
        }
        Object topK = topKAccessor.invoke(request);
        if (topK instanceof Optional<?> optional) {
          topK = optional.orElse(null);
        }
        if (topK instanceof Number number) {
          span.setAttribute(GEN_AI_REQUEST_TOP_K, number.doubleValue());
        }
      } catch (Throwable t) {
        logger.log(FINE, "Failed to read Anthropic request topK", t);
      }
    }
  }
}
