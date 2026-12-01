/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.elasticsearch.rest.v5_0;

import static io.opentelemetry.javaagent.instrumentation.elasticsearch.rest.v5_0.ElasticsearchRest5Singletons.instrumenter;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.elasticsearch.rest.common.v5_0.ElasticsearchRestRequest;
import io.opentelemetry.javaagent.instrumentation.elasticsearch.rest.common.v5_0.ElasticsearchServerTargets;
import io.opentelemetry.javaagent.instrumentation.elasticsearch.rest.common.v5_0.RestResponseListener;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.asm.Advice.AssignReturned.ToArguments.ToArgument;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.http.HttpEntity;
import org.elasticsearch.client.ResponseListener;
import org.elasticsearch.client.RestClient;

class RestClientInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.elasticsearch.client.RestClient");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        namedOneOf("performRequestAsync", "performRequestAsyncNoCatch")
            .and(takesArguments(7))
            .and(takesArgument(0, String.class)) // method
            .and(takesArgument(1, String.class)) // endpoint
            .and(takesArgument(3, named("org.apache.http.HttpEntity")))
            .and(takesArgument(5, named("org.elasticsearch.client.ResponseListener"))),
        getClass().getName() + "$PerformRequestAsyncAdvice");
  }

  @SuppressWarnings("unused")
  public static class PerformRequestAsyncAdvice {

    public static class AdviceScope {
      private final ElasticsearchRestRequest request;
      private final Context context;
      private final ResponseListener responseListener;
      private final Scope scope;

      private AdviceScope(
          ElasticsearchRestRequest request,
          Context parentContext,
          Context context,
          ResponseListener responseListener) {
        this.request = request;
        this.context = context;
        this.responseListener =
            new RestResponseListener(
                responseListener, parentContext, instrumenter(), context, request);
        this.scope = context.makeCurrent();
      }

      @Nullable
      public static AdviceScope start(
          ElasticsearchRestRequest request, ResponseListener responseListener) {
        Context parentContext = Context.current();
        if (!instrumenter().shouldStart(parentContext, request)) {
          return null;
        }
        Context context = instrumenter().start(parentContext, request);
        return new AdviceScope(request, parentContext, context, responseListener);
      }

      public void end(@Nullable Throwable throwable) {
        scope.close();
        if (throwable != null) {
          instrumenter().end(context, request, null, throwable);
        }
        // span ended in RestResponseListener
      }
    }

    @AssignReturned.ToArguments(@ToArgument(value = 5, index = 1))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object[] onEnter(
        @Advice.This RestClient restClient,
        @Advice.Argument(0) String method,
        @Advice.Argument(1) String endpoint,
        @Advice.Argument(3) @Nullable HttpEntity httpEntity,
        @Advice.Argument(5) ResponseListener originalResponseListener) {
      ResponseListener responseListener = originalResponseListener;

      ElasticsearchRestRequest request =
          ElasticsearchRestRequest.create(
              method, endpoint, null, httpEntity, ElasticsearchServerTargets.get(restClient));
      AdviceScope adviceScope = AdviceScope.start(request, responseListener);
      if (adviceScope == null) {
        return new Object[] {null, responseListener};
      }
      responseListener = adviceScope.responseListener;
      return new Object[] {adviceScope, responseListener};
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable Object[] enterResult) {
      if (enterResult == null) {
        return;
      }
      AdviceScope adviceScope = (AdviceScope) enterResult[0];
      if (adviceScope != null) {
        adviceScope.end(throwable);
      }
    }
  }
}
