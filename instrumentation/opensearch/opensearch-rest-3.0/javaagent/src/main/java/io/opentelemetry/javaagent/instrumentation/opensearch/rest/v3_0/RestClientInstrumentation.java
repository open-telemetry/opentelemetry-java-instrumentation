/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opensearch.rest.v3_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static io.opentelemetry.javaagent.instrumentation.opensearch.rest.v3_0.OpenSearchRestSingletons.instrumenter;
import static net.bytebuddy.matcher.ElementMatchers.named;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.opensearch.rest.common.v1_0.OpenSearchRestRequest;
import io.opentelemetry.javaagent.instrumentation.opensearch.rest.common.v1_0.OpenSearchServerTargets;
import io.opentelemetry.javaagent.instrumentation.opensearch.rest.common.v1_0.RestResponseListener;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.asm.Advice.AssignReturned.ToArguments.ToArgument;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.opensearch.client.Request;
import org.opensearch.client.Response;
import org.opensearch.client.ResponseListener;
import org.opensearch.client.RestClient;

class RestClientInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.opensearch.client.RestClient");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("performRequest").and(takesArguments(named("org.opensearch.client.Request"))),
        getClass().getName() + "$PerformRequestAdvice");
    transformer.applyAdviceToMethod(
        named("performRequestAsync")
            .and(
                takesArguments(
                    named("org.opensearch.client.Request"),
                    named("org.opensearch.client.ResponseListener"))),
        getClass().getName() + "$PerformRequestAsyncAdvice");
  }

  public static class AdviceScope {
    private final OpenSearchRestRequest otelRequest;
    private final Context context;
    private final Scope scope;

    private AdviceScope(OpenSearchRestRequest otelRequest, Context context, Scope scope) {
      this.otelRequest = otelRequest;
      this.context = context;
      this.scope = scope;
    }

    @Nullable
    public static AdviceScope start(RestClient restClient, Request request) {
      Context parentContext = Context.current();
      OpenSearchRestRequest otelRequest =
          OpenSearchRestRequest.create(
              request.getMethod(), OpenSearchServerTargets.get(restClient));
      if (!instrumenter().shouldStart(parentContext, otelRequest)) {
        return null;
      }
      Context context = instrumenter().start(parentContext, otelRequest);
      return new AdviceScope(otelRequest, context, context.makeCurrent());
    }

    public static Object[] start(
        RestClient restClient, Request request, ResponseListener responseListener) {
      Context parentContext = Context.current();
      OpenSearchRestRequest otelRequest =
          OpenSearchRestRequest.create(
              request.getMethod(), OpenSearchServerTargets.get(restClient));
      if (!instrumenter().shouldStart(parentContext, otelRequest)) {
        return new Object[] {null, responseListener};
      }
      Context context = instrumenter().start(parentContext, otelRequest);
      ResponseListener wrappedListener =
          new RestResponseListener(
              responseListener,
              parentContext,
              instrumenter(),
              context,
              otelRequest,
              OpenSearchRestSingletons::convertResponse);
      return new Object[] {
        new AdviceScope(otelRequest, context, context.makeCurrent()), wrappedListener
      };
    }

    public void endWithResponse(@Nullable Response response, @Nullable Throwable throwable) {
      scope.close();
      instrumenter()
          .end(context, otelRequest, OpenSearchRestSingletons.convertResponse(response), throwable);
    }

    public void endWithListener(@Nullable Throwable throwable) {
      scope.close();
      if (throwable != null) {
        instrumenter().end(context, otelRequest, null, throwable);
      }
      // span ended in RestResponseListener
    }
  }

  @SuppressWarnings("unused")
  public static class PerformRequestAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    @Nullable
    public static AdviceScope onEnter(
        @Advice.This RestClient restClient, @Advice.Argument(0) Request request) {
      return AdviceScope.start(restClient, request);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Return @Nullable Response response,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.endWithResponse(response, throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class PerformRequestAsyncAdvice {

    @AssignReturned.ToArguments(@ToArgument(value = 1, index = 1))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object[] onEnter(
        @Advice.This RestClient restClient,
        @Advice.Argument(0) Request request,
        @Advice.Argument(1) ResponseListener originalResponseListener) {
      return AdviceScope.start(restClient, request, originalResponseListener);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable, @Advice.Enter Object[] enterResult) {
      AdviceScope adviceScope = (AdviceScope) enterResult[0];
      if (adviceScope != null) {
        adviceScope.endWithListener(throwable);
      }
    }
  }
}
