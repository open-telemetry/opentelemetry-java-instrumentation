/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

public class HttpResponseInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("io.vertx.core.http.impl.HttpClientResponseImpl");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(named("handleEnd"), getClass().getName() + "$EndAdvice");
    transformer.applyAdviceToMethod(
        named("handleException").and(takesArgument(0, Throwable.class)),
        getClass().getName() + "$ExceptionAdvice");
    transformer.applyAdviceToMethod(
        namedOneOf("handleChunk", "handleUnknownFrame", "handlePriorityChange"),
        getClass().getName() + "$CallbackAdvice");
  }

  public static class AdviceScope {
    private static final VirtualField<HttpClientRequest, Contexts> CONTEXTS =
        VirtualField.find(HttpClientRequest.class, Contexts.class);

    private final Scope scope;

    @Nullable
    public static AdviceScope start(
        HttpClientRequest request,
        @Nullable HttpClientResponse response,
        @Nullable Throwable throwable) {
      Contexts contexts = CONTEXTS.get(request);
      if (contexts == null) {
        return null;
      }
      if (throwable != null
          || (response != null && (response.statusCode() >= 200 || response.statusCode() == 101))) {
        contexts.end(request, response, throwable);
      }
      return new AdviceScope(contexts.parentContext);
    }

    private AdviceScope(Context context) {
      scope = context.makeCurrent();
    }

    public void end() {
      scope.close();
    }
  }

  @SuppressWarnings("unused")
  public static class EndAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.This HttpClientResponse response,
        @Advice.FieldValue("request") HttpClientRequest request) {
      return AdviceScope.start(request, response, null);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable AdviceScope scope) {
      if (scope != null) {
        scope.end();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ExceptionAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.This HttpClientResponse response,
        @Advice.FieldValue("request") HttpClientRequest request,
        @Advice.Argument(0) Throwable throwable) {
      return AdviceScope.start(request, response, throwable);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable AdviceScope scope) {
      if (scope != null) {
        scope.end();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class CallbackAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(@Advice.FieldValue("request") HttpClientRequest request) {
      return AdviceScope.start(request, null, null);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable AdviceScope scope) {
      if (scope != null) {
        scope.end();
      }
    }
  }
}
