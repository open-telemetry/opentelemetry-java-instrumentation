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

  static final class ResponseEvent {
    private static final VirtualField<HttpClientRequest, Contexts> CONTEXTS =
        VirtualField.find(HttpClientRequest.class, Contexts.class);

    @Nullable
    static Context callbackContext(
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
      return contexts.parentContext;
    }

    private ResponseEvent() {}
  }

  @SuppressWarnings("unused")
  public static class EndAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope onEnter(
        @Advice.This HttpClientResponse response,
        @Advice.FieldValue("request") HttpClientRequest request) {
      Context context = ResponseEvent.callbackContext(request, response, null);
      return context == null ? null : context.makeCurrent();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable Scope scope) {
      if (scope != null) {
        scope.close();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ExceptionAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope onEnter(
        @Advice.This HttpClientResponse response,
        @Advice.FieldValue("request") HttpClientRequest request,
        @Advice.Argument(0) Throwable throwable) {
      Context context = ResponseEvent.callbackContext(request, response, throwable);
      return context == null ? null : context.makeCurrent();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable Scope scope) {
      if (scope != null) {
        scope.close();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class CallbackAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope onEnter(@Advice.FieldValue("request") HttpClientRequest request) {
      Context context = ResponseEvent.callbackContext(request, null, null);
      return context == null ? null : context.makeCurrent();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable Scope scope) {
      if (scope != null) {
        scope.close();
      }
    }
  }
}
