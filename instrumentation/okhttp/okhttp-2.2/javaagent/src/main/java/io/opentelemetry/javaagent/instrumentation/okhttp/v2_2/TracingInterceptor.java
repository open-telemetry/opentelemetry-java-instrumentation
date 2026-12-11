/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.okhttp.v2_2;

import com.squareup.okhttp.Connection;
import com.squareup.okhttp.Interceptor;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.Response;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.io.IOException;
import java.util.List;
import javax.annotation.Nullable;

public class TracingInterceptor implements Interceptor {
  private static final ContextKey<Context> INTERCEPTOR_CONTEXT =
      ContextKey.named("okhttp-2.2-interceptor-context");

  private final Instrumenter<Request, Response> instrumenter;
  private final ContextPropagators propagators;

  public TracingInterceptor(
      Instrumenter<Request, Response> instrumenter, ContextPropagators propagators) {
    this.instrumenter = instrumenter;
    this.propagators = propagators;
  }

  @Override
  public Response intercept(Chain chain) throws IOException {
    Context parentContext = Context.current();
    Request request = chain.request();

    if (!instrumenter.shouldStart(parentContext, request)) {
      return chain.proceed(request);
    }

    Context context =
        instrumenter.start(parentContext, request).with(INTERCEPTOR_CONTEXT, parentContext);
    request = injectContextToRequest(request, context);

    Response response;
    try (Scope ignored = context.makeCurrent()) {
      response = chain.proceed(request);
    } catch (Throwable t) {
      instrumenter.end(context, request, null, t);
      throw t;
    }
    instrumenter.end(context, request, response, null);
    return response;
  }

  // Request is immutable so we need to create a new request when injecting context propagation
  // headers
  private Request injectContextToRequest(Request request, Context context) {
    Request.Builder requestBuilder = request.newBuilder();
    propagators
        .getTextMapPropagator()
        .inject(context, requestBuilder, RequestBuilderHeaderSetter.INSTANCE);
    return requestBuilder.build();
  }

  @Nullable
  public static Context applicationContext() {
    return Context.current().get(INTERCEPTOR_CONTEXT);
  }

  public static void wrapInterceptors(List<Interceptor> interceptors) {
    for (int i = 0; i < interceptors.size(); i++) {
      Interceptor interceptor = interceptors.get(i);
      if (!(interceptor instanceof TracingInterceptor)
          && !(interceptor instanceof ContextRestoringInterceptor)) {
        interceptors.set(i, new ContextRestoringInterceptor(interceptor));
      }
    }
  }

  private static final class ContextRestoringInterceptor implements Interceptor {
    private final Interceptor delegate;

    private ContextRestoringInterceptor(Interceptor delegate) {
      this.delegate = delegate;
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
      Context context = Context.current();
      Context interceptorContext = context.get(INTERCEPTOR_CONTEXT);
      if (interceptorContext == null) {
        return delegate.intercept(chain);
      }
      try (Scope ignored = interceptorContext.makeCurrent()) {
        return delegate.intercept(new ContextRestoringChain(chain, context));
      }
    }
  }

  private static final class ContextRestoringChain implements Chain {
    private final Chain delegate;
    private final Context context;

    private ContextRestoringChain(Chain delegate, Context context) {
      this.delegate = delegate;
      this.context = context;
    }

    @Override
    public Request request() {
      return delegate.request();
    }

    @Override
    public Response proceed(Request request) throws IOException {
      Context nextContext = context.with(INTERCEPTOR_CONTEXT, Context.current());
      try (Scope ignored = nextContext.makeCurrent()) {
        return delegate.proceed(request);
      }
    }

    @Nullable
    @Override
    public Connection connection() {
      return delegate.connection();
    }
  }
}
