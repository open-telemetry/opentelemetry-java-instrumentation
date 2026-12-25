/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.ASYNC_HANDLER_REQUEST_STATE;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.RESPONSE_STATE;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.SENDER_CONTEXT;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.netty.handler.codec.http.HttpRequest;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.ResponseFutureState;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.asynchttpclient.AsyncHandler;
import org.asynchttpclient.netty.NettyResponseFuture;
import org.asynchttpclient.netty.request.NettyRequest;

class NettyRequestSenderInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.asynchttpclient.netty.request.NettyRequestSender");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("writeRequest")
            .and(takesArgument(0, named("org.asynchttpclient.netty.NettyResponseFuture")))
            .and(takesArgument(1, named("io.netty.channel.Channel")))
            .and(isPublic()),
        getClass().getName() + "$MountContextAdvice");

    transformer.applyAdviceToMethod(
        named("newNettyRequestAndResponseFuture")
            .and(takesArgument(0, named("org.asynchttpclient.Request")))
            .and(takesArgument(1, named("org.asynchttpclient.AsyncHandler")))
            .and(takesArgument(2, named("org.asynchttpclient.netty.NettyResponseFuture")))
            .and(returns(named("org.asynchttpclient.netty.NettyResponseFuture"))),
        getClass().getName() + "$RememberNettyRequestAdvice");
  }

  @SuppressWarnings("unused")
  public static class MountContextAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope mountContext(@Advice.Argument(0) NettyResponseFuture<?> responseFuture) {
      Context context = SENDER_CONTEXT.get(responseFuture);
      return context == null ? null : context.makeCurrent();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void unmountContext(@Advice.Enter @Nullable Scope scope) {
      if (scope != null) {
        scope.close();
      }
    }
  }

  @SuppressWarnings("unused")
  public static class RememberNettyRequestAdvice {

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void rememberNettyRequest(
        @Advice.Argument(1) AsyncHandler<?> handler,
        @Advice.Argument(2) @Nullable NettyResponseFuture<?> originalFuture,
        @Advice.Return NettyResponseFuture<?> responseFuture) {
      // Redirects and retries replace the request but reuse the native future.
      ResponseFutureState response = RESPONSE_STATE.get(responseFuture);
      if (originalFuture == null && response == null) {
        response = new ResponseFutureState();
        RESPONSE_STATE.set(responseFuture, response);
        // A delegating client may never call toCompletableFuture on its wrapper.
        AsyncHandlerRequestState state = ASYNC_HANDLER_REQUEST_STATE.get(handler);
        RequestContext request = state == null ? null : state.get();
        SENDER_CONTEXT.set(
            responseFuture, request == null ? Context.current() : request.getContext());
        if (request != null) {
          request.setResponseState(response);
        }
      }
      if (response != null) {
        NettyRequest request = responseFuture.getNettyRequest();
        HttpRequest httpRequest = request == null ? null : request.getHttpRequest();
        response.httpVersion = httpRequest == null ? null : httpRequest.getProtocolVersion();
      }
    }
  }
}
