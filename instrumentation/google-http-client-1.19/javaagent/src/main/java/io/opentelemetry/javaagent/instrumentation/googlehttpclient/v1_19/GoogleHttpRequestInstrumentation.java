/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.googlehttpclient.v1_19;

import static io.opentelemetry.javaagent.instrumentation.googlehttpclient.v1_19.GoogleHttpClientSingletons.instrumenter;
import static java.util.logging.Level.FINE;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import com.google.api.client.http.HttpRequest;
import com.google.api.client.http.HttpResponse;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.Future;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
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
        isPublic().and(named("executeAsync")).and(takesArguments(Executor.class)),
        getClass().getName() + "$ExecuteAsyncAdvice");
  }

  public static final class AdviceScope {
    private final Context context;
    private final HttpRequest request;
    private final Scope scope;

    @Nullable
    private static AdviceScope start(HttpRequest request) {
      Context context = startContext(request);
      return context == null ? null : new AdviceScope(context, request);
    }

    private AdviceScope(Context context, HttpRequest request) {
      this.context = context;
      this.request = request;
      this.scope = context.makeCurrent();
    }

    @Nullable
    private static Context startContext(HttpRequest request) {
      Context parentContext = Context.current();
      return instrumenter().shouldStart(parentContext, request)
          ? instrumenter().start(parentContext, request)
          : null;
    }

    private void end(@Nullable HttpResponse response, @Nullable Throwable throwable) {
      scope.close();
      instrumenter().end(context, request, response, throwable);
    }
  }

  @SuppressWarnings("unused")
  public static class ExecuteAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope methodEnter(@Advice.This HttpRequest request) {
      // The async task owns the scope and ends its span when its future becomes terminal.
      return ResponseFuture.currentAsyncRequest.get() == request
          ? null
          : AdviceScope.start(request);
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

      return AsyncAdviceScope.start(request, executor);
    }

    @Nullable
    @AssignReturned.ToReturned
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static Future<HttpResponse> methodExit(
        @Advice.Return @Nullable Future<HttpResponse> future,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AsyncAdviceScope scope) {
      return scope == null ? future : scope.end(future, throwable);
    }
  }

  public static final class AsyncAdviceScope implements Executor {
    private final Executor delegate;
    private final RequestState state;
    private final Scope scope;
    @Nullable private ResponseFuture submittedTask;

    @Nullable
    private static AsyncAdviceScope start(HttpRequest request, Executor executor) {
      Context context = AdviceScope.startContext(request);
      return context == null
          ? null
          : new AsyncAdviceScope(executor, new RequestState(context, request));
    }

    private AsyncAdviceScope(Executor delegate, RequestState state) {
      this.delegate = delegate;
      this.state = state;
      this.scope = state.context.makeCurrent();
    }

    @Override
    public void execute(Runnable command) {
      // HttpRequest submits and returns the same FutureTask. Preserve that relationship so the
      // executor can cancel the task as well as the caller.
      @SuppressWarnings("unchecked")
      RunnableFuture<HttpResponse> task = (RunnableFuture<HttpResponse>) command;
      ResponseFuture wrapped = new ResponseFuture(task, state);
      submittedTask = wrapped;
      delegate.execute(wrapped);
    }

    @Nullable
    private Future<HttpResponse> end(
        @Nullable Future<HttpResponse> future, @Nullable Throwable throwable) {
      scope.close();
      if (throwable != null) {
        if (submittedTask == null) {
          state.end(null, throwable);
        } else {
          submittedTask.complete(throwable);
        }
        return future;
      }
      return submittedTask == null ? future : submittedTask;
    }
  }

  private static final class RequestState {
    private static final Logger logger = Logger.getLogger(RequestState.class.getName());

    private final Context context;
    private final HttpRequest request;

    private RequestState(Context context, HttpRequest request) {
      this.context = context;
      this.request = request;
    }

    private void end(@Nullable HttpResponse response, @Nullable Throwable throwable) {
      try {
        instrumenter().end(context, request, response, throwable);
      } catch (Throwable t) {
        logger.log(FINE, "Failed to end Google HTTP client span", t);
      }
    }
  }

  private static final class ResponseFuture implements RunnableFuture<HttpResponse> {
    private static final ScopedThreadValue<HttpRequest> currentAsyncRequest =
        new ScopedThreadValue<>();

    private final RunnableFuture<HttpResponse> delegate;
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicReference<RequestState> pending;

    private ResponseFuture(RunnableFuture<HttpResponse> delegate, RequestState state) {
      this.delegate = delegate;
      this.pending = new AtomicReference<>(state);
    }

    @Override
    public void run() {
      // Only the invocation that runs the delegate may read its result after run() returns.
      if (!started.compareAndSet(false, true)) {
        return;
      }
      RequestState state = pending.get();
      if (state == null) {
        delegate.run();
        return;
      }
      HttpRequest previous = currentAsyncRequest.set(state.request);
      try (Scope ignored = state.context.makeCurrent()) {
        delegate.run();
      } finally {
        currentAsyncRequest.restore(previous);
      }
      complete(null);
    }

    @Override
    public boolean cancel(boolean mayInterruptIfRunning) {
      boolean cancelled = delegate.cancel(mayInterruptIfRunning);
      if (cancelled) {
        complete(null);
      }
      return cancelled;
    }

    private void complete(@Nullable Throwable submissionFailure) {
      // run(), cancel(), and submission failure can race. Release tracing state on completion.
      RequestState state = pending.getAndSet(null);
      if (state == null) {
        return;
      }
      if (submissionFailure != null) {
        state.end(null, submissionFailure);
        return;
      }

      // FutureTask is terminal after its run() returns or its cancel() succeeds. The task can
      // still finish executing when cancelled, so use the future's result rather than execute()'s.
      try {
        state.end(delegate.get(), null);
      } catch (CancellationException ignored) {
        // Intentional cancellation is not an HTTP error.
        state.end(null, null);
      } catch (ExecutionException e) {
        state.end(null, e.getCause());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        state.end(null, e);
      }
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
