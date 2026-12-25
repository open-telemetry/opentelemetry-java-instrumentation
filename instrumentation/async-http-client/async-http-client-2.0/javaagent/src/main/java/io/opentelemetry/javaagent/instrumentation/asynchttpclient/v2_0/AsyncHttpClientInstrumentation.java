/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.ASYNC_HANDLER_REQUEST_CONTEXT;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.instrumenter;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.asynchttpclient.AsyncHandler;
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

      // TODO (trask) instead of using VirtualField, wrap the AsyncHandler in an
      // instrumented AsyncHandler which delegates to the original AsyncHandler
      // (similar to other http client instrumentations, and needed for library instrumentation)
      //
      // when doing this, note that AsyncHttpClient has different behavior if the AsyncHandler also
      // implements ProgressAsyncHandler or StreamedAsyncHandler (or both)
      // so four wrappers are needed to match the different combinations so that the wrapper won't
      // affect the behavior
      //
      // when doing this, also note that there was a breaking change in AsyncHandler between 2.0 and
      // 2.1, so the instrumentation module will need to be essentially duplicated (or a common
      // module introduced)

      AtomicReference<RequestContext> state = new AtomicReference<>(requestContext);
      ASYNC_HANDLER_REQUEST_CONTEXT.set(handler, state);
      return new AdviceScope(state, context);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable AdviceScope scope, @Advice.Thrown @Nullable Throwable throwable) {
      if (scope != null) {
        scope.end(throwable);
      }
    }

    public static class AdviceScope {
      private final AtomicReference<RequestContext> state;
      private final Scope scope;

      private AdviceScope(AtomicReference<RequestContext> state, Context context) {
        this.state = state;
        this.scope = context.makeCurrent();
      }

      private void end(@Nullable Throwable throwable) {
        scope.close();
        if (throwable != null) {
          RequestContext requestContext = state.getAndSet(null);
          if (requestContext != null) {
            instrumenter().end(requestContext.getContext(), requestContext, null, throwable);
          }
        }
      }
    }
  }
}
