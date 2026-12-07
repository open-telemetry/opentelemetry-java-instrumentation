/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.ASYNC_HANDLER_REQUEST_STATE;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.currentRequestState;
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
    public static ExecuteRequestState onEnter(
        @Advice.Argument(0) Request request, @Advice.Argument(1) AsyncHandler<?> handler) {
      Context parentContext = Context.current();
      RequestContext requestContext = new RequestContext(parentContext, request);
      Scope scope = null;
      AsyncHandlerRequestState<RequestContext> requestState = null;
      if (instrumenter().shouldStart(parentContext, requestContext)) {
        Context context = instrumenter().start(parentContext, requestContext);
        requestContext.setContext(context);
        requestState = new AsyncHandlerRequestState<>(requestContext);

        // TODO (trask) instead of using VirtualField, wrap the AsyncHandler in an
        // instrumented AsyncHandler which delegates to the original AsyncHandler
        // (similar to other http client instrumentations, and needed for library instrumentation)
        //
        // when doing this, note that AsyncHttpClient has different behavior if the AsyncHandler
        // also
        // implements ProgressAsyncHandler or StreamedAsyncHandler (or both)
        // so four wrappers are needed to match the different combinations so that the wrapper won't
        // affect the behavior
        //
        // when doing this, also note that there was a breaking change in AsyncHandler between 2.0
        // and
        // 2.1, so the instrumentation module will need to be essentially duplicated (or a common
        // module introduced)
        ASYNC_HANDLER_REQUEST_STATE.set(handler, requestState);
        scope = context.makeCurrent();
      }

      ExecuteRequestState executionState = new ExecuteRequestState(scope, requestState);
      executionState.previousRequestState = currentRequestState().set(requestState);
      return executionState;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable ExecuteRequestState state,
        @Advice.Return @Nullable ListenableFuture<?> result,
        @Advice.Thrown @Nullable Throwable throwable) {
      if (state != null) {
        currentRequestState().restore(state.previousRequestState);
        if (state.scope != null) {
          state.scope.close();
        }
        if (throwable == null && result != null && state.requestState != null) {
          AsyncHttpClientSingletons.associateRequestState(result, state.requestState);
        }
      }
      // span ended in ResponseAdvice or ResponseFailureAdvice
    }

    public static class ExecuteRequestState {
      @Nullable private final Scope scope;
      @Nullable private final AsyncHandlerRequestState<RequestContext> requestState;
      @Nullable private AsyncHandlerRequestState<RequestContext> previousRequestState;

      private ExecuteRequestState(
          @Nullable Scope scope, @Nullable AsyncHandlerRequestState<RequestContext> requestState) {
        this.scope = scope;
        this.requestState = requestState;
      }
    }
  }
}
