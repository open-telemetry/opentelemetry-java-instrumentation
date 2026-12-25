/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.ASYNC_HANDLER_REQUEST_STATE;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.instrumenter;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.asynchttpclient.AsyncHandler;
import org.asynchttpclient.ListenableFuture;
import org.asynchttpclient.Request;

class AsyncHttpClientInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("org.asynchttpclient.AsyncHttpClient");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("org.asynchttpclient.AsyncHttpClient"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("executeRequest")
            .and(takesArgument(0, named("org.asynchttpclient.Request")))
            .and(takesArgument(1, named("org.asynchttpclient.AsyncHandler")))
            .and(isPublic()),
        getClass().getName() + "$ExecuteRequestAdvice");
  }

  @SuppressWarnings("unused")
  public static class ExecuteRequestAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.Argument(0) Request request, @Advice.Argument(1) AsyncHandler<?> handler) {
      Context parentContext = Context.current();
      RequestContext requestContext = new RequestContext(parentContext, request);
      if (!instrumenter().shouldStart(parentContext, requestContext)) {
        return null;
      }

      Context context = instrumenter().start(parentContext, requestContext);
      requestContext.setContext(context);
      // AHC dispatch depends on the handler's ProgressAsyncHandler and StreamedAsyncHandler types.
      AsyncHandlerRequestState state = new AsyncHandlerRequestState(requestContext);
      ASYNC_HANDLER_REQUEST_STATE.set(handler, state);
      return new AdviceScope(state, context);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable AdviceScope scope,
        @Advice.Return @Nullable ListenableFuture<?> result,
        @Advice.Thrown @Nullable Throwable throwable) {
      if (scope != null) {
        scope.end(result, throwable);
      }
    }

    public static class AdviceScope {
      private final Scope scope;
      private final AsyncHandlerRequestState state;

      private AdviceScope(AsyncHandlerRequestState state, Context context) {
        this.state = state;
        scope = context.makeCurrent();
      }

      private void end(@Nullable ListenableFuture<?> result, @Nullable Throwable throwable) {
        scope.close();
        if (throwable != null) {
          RequestContext request = state.take();
          if (request != null) {
            request.end(null, throwable);
          }
        } else if (result != null && state.get() != null) {
          AsyncHttpClientSingletons.associateRequestState(result, state);
        }
      }
    }
  }
}
