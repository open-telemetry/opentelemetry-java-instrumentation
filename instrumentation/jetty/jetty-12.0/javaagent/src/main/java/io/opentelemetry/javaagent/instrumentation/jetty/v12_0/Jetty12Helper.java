/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jetty.v12_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.javaagent.bootstrap.servlet.AppServerBridge;
import io.opentelemetry.javaagent.bootstrap.servlet.ServletAsyncContext;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;
import org.eclipse.jetty.server.HttpStream;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;

class Jetty12Helper {
  private final Instrumenter<Request, Response> instrumenter;

  Jetty12Helper(Instrumenter<Request, Response> instrumenter) {
    this.instrumenter = instrumenter;
  }

  boolean shouldStart(Context parentContext, Request request) {
    return instrumenter.shouldStart(parentContext, request);
  }

  RequestCompletion start(Context parentContext, Request request, Response response) {
    Context context = instrumenter.start(parentContext, request);
    RequestCompletion completion = new RequestCompletion(context, request, response);
    try {
      request.addFailureListener(completion::end);
      // detect request completion
      // https://github.com/jetty/jetty.project/blob/52d94174e2c7a6e794c6377dcf9cd3ed0b9e1806/jetty-core/jetty-server/src/main/java/org/eclipse/jetty/server/handler/EventsHandler.java#L75
      request.addHttpStreamWrapper(stream ->
          new HttpStream.Wrapper(stream) {
            @Override
            public void succeeded() {
              completion.end(null);
              super.succeeded();
            }

            @Override
            public void failed(Throwable throwable) {
              completion.end(throwable);
              super.failed(throwable);
            }
          });
    } catch (Throwable t) {
      // A read-only request can reject the stream wrapper after registering the failure listener.
      // Registration failed before we observed an HTTP response.
      completion.end(null, t);
      throw t;
    }

    return completion;
  }

  final class RequestCompletion {
    private final Context context;
    private final Request request;
    private final Response response;
    private final AtomicBoolean ended = new AtomicBoolean();

    private RequestCompletion(Context context, Request request, Response response) {
      this.context = context;
      this.request = request;
      this.response = response;
    }

    Context context() {
      return context;
    }

    void end(@Nullable Throwable error) {
      end(response, error);
    }

    private void end(@Nullable Response endResponse, @Nullable Throwable error) {
      if (!ended.compareAndSet(false, true)) {
        return;
      }
      if (endResponse != null) {
        error = AppServerBridge.getException(context, error);
        error = ServletAsyncContext.getAsyncException(context, error);
      }
      instrumenter.end(context, request, endResponse, error);
    }
  }
}
