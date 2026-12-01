/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jetty.v12_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.javaagent.bootstrap.servlet.AppServerBridge;
import io.opentelemetry.javaagent.bootstrap.servlet.ServletAsyncContext;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;
import org.eclipse.jetty.server.HttpStream;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;

class Jetty12Helper {
  private static final ContextKey<AtomicBoolean> ENDED = ContextKey.named("jetty-request-ended");

  private final Instrumenter<Request, Response> instrumenter;

  Jetty12Helper(Instrumenter<Request, Response> instrumenter) {
    this.instrumenter = instrumenter;
  }

  boolean shouldStart(Context parentContext, Request request) {
    return instrumenter.shouldStart(parentContext, request);
  }

  Context start(Context parentContext, Request request, Response response) {
    AtomicBoolean ended = new AtomicBoolean();
    Context context = instrumenter.start(parentContext, request).with(ENDED, ended);
    try {
      request.addFailureListener(throwable -> end(context, request, response, throwable));
      // detect request completion
      // https://github.com/jetty/jetty.project/blob/52d94174e2c7a6e794c6377dcf9cd3ed0b9e1806/jetty-core/jetty-server/src/main/java/org/eclipse/jetty/server/handler/EventsHandler.java#L75
      request.addHttpStreamWrapper(stream ->
          new HttpStream.Wrapper(stream) {
            @Override
            public void succeeded() {
              end(context, request, response, null);
              super.succeeded();
            }

            @Override
            public void failed(Throwable throwable) {
              end(context, request, response, throwable);
              super.failed(throwable);
            }
          });
    } catch (Throwable t) {
      end(context, request, response, t);
      throw t;
    }

    return context;
  }

  void end(Context context, Request request, Response response, @Nullable Throwable error) {
    AtomicBoolean ended = context.get(ENDED);
    // Setup can fail after a listener was registered; only one path owns completion.
    if (ended != null && !ended.compareAndSet(false, true)) {
      return;
    }
    error = AppServerBridge.getException(context, error);
    error = ServletAsyncContext.getAsyncException(context, error);

    instrumenter.end(context, request, response, error);
  }
}
