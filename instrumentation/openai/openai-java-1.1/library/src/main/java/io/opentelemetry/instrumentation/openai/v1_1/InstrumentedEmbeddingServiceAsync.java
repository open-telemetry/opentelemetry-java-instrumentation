/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import com.openai.core.RequestOptions;
import com.openai.models.embeddings.CreateEmbeddingResponse;
import com.openai.models.embeddings.EmbeddingCreateParams;
import com.openai.services.async.EmbeddingServiceAsync;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.CompletableFutureBridge;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;

final class InstrumentedEmbeddingServiceAsync
    extends DelegatingInvocationHandler<EmbeddingServiceAsync> {

  private final Instrumenter<EmbeddingCreateParams, CreateEmbeddingResponse> instrumenter;

  InstrumentedEmbeddingServiceAsync(
      EmbeddingServiceAsync delegate,
      Instrumenter<EmbeddingCreateParams, CreateEmbeddingResponse> instrumenter) {
    super(delegate);
    this.instrumenter = instrumenter;
  }

  @Override
  protected Class<EmbeddingServiceAsync> getProxyType() {
    return EmbeddingServiceAsync.class;
  }

  @Override
  protected EmbeddingServiceAsync wrap(EmbeddingServiceAsync delegate) {
    return new InstrumentedEmbeddingServiceAsync(delegate, instrumenter).createProxy();
  }

  @Override
  public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
    String methodName = method.getName();
    Class<?>[] parameterTypes = method.getParameterTypes();

    if (methodName.equals("create")
        && parameterTypes.length >= 1
        && parameterTypes[0] == EmbeddingCreateParams.class) {
      if (parameterTypes.length == 1) {
        return create((EmbeddingCreateParams) args[0], RequestOptions.none());
      } else if (parameterTypes.length == 2 && parameterTypes[1] == RequestOptions.class) {
        return create((EmbeddingCreateParams) args[0], (RequestOptions) args[1]);
      }
    }

    return super.invoke(proxy, method, args);
  }

  private CompletableFuture<CreateEmbeddingResponse> create(
      EmbeddingCreateParams request, RequestOptions requestOptions) {
    Context parentContext = Context.current();
    if (!instrumenter.shouldStart(parentContext, request)) {
      return delegate.create(request, requestOptions);
    }

    Context context = instrumenter.start(parentContext, request);
    CompletableFuture<CreateEmbeddingResponse> future;
    try (Scope ignored = context.makeCurrent()) {
      future = delegate.create(request, requestOptions);
    } catch (Throwable t) {
      instrumenter.end(context, request, null, t);
      throw t;
    }

    return CompletableFutureBridge.wrap(
        future, parentContext, (res, t) -> instrumenter.end(context, request, res, t));
  }
}
