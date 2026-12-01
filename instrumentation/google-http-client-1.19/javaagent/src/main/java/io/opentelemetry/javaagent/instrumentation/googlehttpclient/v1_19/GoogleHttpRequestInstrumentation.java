/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.googlehttpclient.v1_19;

import static io.opentelemetry.javaagent.instrumentation.googlehttpclient.v1_19.GoogleHttpClientSingletons.instrumenter;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import com.google.api.client.http.HttpRequest;
import com.google.api.client.http.HttpResponse;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.asm.Advice.AssignReturned.ToArguments.ToArgument;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class GoogleHttpRequestInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    // HttpRequest is a final class.  Only need to instrument it exactly
    // Note: the rest of com.google.api is ignored in AdditionalLibraryIgnoresMatcher to speed
    // things up
    return named("com.google.api.client.http.HttpRequest");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isPublic().and(named("execute")).and(takesArguments(0)),
        getClass().getName() + "$ExecuteAdvice");

    transformer.applyAdviceToMethod(
        isPublic().and(named("executeAsync")).and(takesArgument(0, Executor.class)),
        getClass().getName() + "$ExecuteAsyncAdvice");
  }

  public static class AdviceScope {

    private final RequestState state;
    private final Scope scope;

    private AdviceScope(RequestState state) {
      this.state = state;
      this.scope = state.context.makeCurrent();
    }

    @Nullable
    public static AdviceScope start(HttpRequest request) {
      Context parentContext = Context.current();
      if (!instrumenter().shouldStart(parentContext, request)) {
        return null;
      }

      Context context = instrumenter().start(parentContext, request);
      return new AdviceScope(new RequestState(context, request));
    }

    public void end(@Nullable HttpResponse response, @Nullable Throwable throwable) {
      scope.close();
      state.end(response, throwable);
    }
  }

  @SuppressWarnings("unused")
  public static class ExecuteAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope methodEnter(@Advice.This HttpRequest request) {

      RequestState state = Context.current().get(RequestState.KEY);
      if (state != null && state.request == request) {
        return new AdviceScope(state);
      }

      return AdviceScope.start(request);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void methodExit(
        @Advice.Return @Nullable HttpResponse response,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope scope) {

      if (scope != null) {
        scope.end(response, throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ExecuteAsyncAdvice {

    @Nullable
    @AssignReturned.ToArguments(@ToArgument(0))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AsyncAdviceScope methodEnter(
        @Advice.This HttpRequest request, @Advice.Argument(0) Executor executor) {

      AdviceScope scope = AdviceScope.start(request);
      return scope == null ? null : new AsyncAdviceScope(scope, executor);
    }

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static Future<HttpResponse> methodExit(
        @Advice.Return Future<HttpResponse> future,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AsyncAdviceScope scope) {

      if (scope != null) {
        scope.scope.close();
        if (throwable != null) {
          scope.state.end(null, throwable);
        } else {
          return new ResponseFuture(future, scope.state);
        }
      }
      return future;
    }
  }

  public static class AsyncAdviceScope implements Executor {
    private final RequestState state;
    private final Scope scope;
    private final Executor delegate;

    private AsyncAdviceScope(AdviceScope scope, Executor delegate) {
      this.state = scope.state;
      this.scope = scope.scope;
      this.delegate = delegate;
    }

    @Override
    public void execute(Runnable command) {
      // Carry operation state with the task, not the reusable request. This also covers a task
      // that has started its callable when cancellation wins the race with execute().
      Context context = state.context.with(RequestState.KEY, state);
      delegate.execute(context.wrap(command));
    }
  }

  private static class RequestState {
    private static final ContextKey<RequestState> KEY =
        ContextKey.named("google-http-client-request-state");
    private static final Logger logger = Logger.getLogger(RequestState.class.getName());

    private final Context context;
    private final HttpRequest request;
    private final AtomicBoolean ended = new AtomicBoolean();

    private RequestState(Context context, HttpRequest request) {
      this.context = context;
      this.request = request;
    }

    private void end(@Nullable HttpResponse response, @Nullable Throwable throwable) {
      if (ended.compareAndSet(false, true)) {
        try {
          instrumenter().end(context, request, response, throwable);
        } catch (Throwable t) {
          logger.log(Level.FINE, "Failed to end Google HTTP client span", t);
        }
      }
    }
  }

  private static class ResponseFuture implements Future<HttpResponse> {
    private final Future<HttpResponse> delegate;
    private final RequestState state;

    private ResponseFuture(Future<HttpResponse> delegate, RequestState state) {
      this.delegate = delegate;
      this.state = state;
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
      boolean cancelled = delegate.cancel(mayInterruptIfRunning);
      if (cancelled) {
        state.end(null, new CancellationException());
      }
      return cancelled;
    }

    @Override
    public boolean isCancelled() {
      return delegate.isCancelled();
    }

    @Override
    public boolean isDone() {
      return delegate.isDone();
    }

    @Override
    public HttpResponse get() throws InterruptedException, ExecutionException {
      return delegate.get();
    }

    @Override
    public HttpResponse get(long timeout, TimeUnit unit)
        throws InterruptedException, ExecutionException, TimeoutException {
      return delegate.get(timeout, unit);
    }
  }
}
