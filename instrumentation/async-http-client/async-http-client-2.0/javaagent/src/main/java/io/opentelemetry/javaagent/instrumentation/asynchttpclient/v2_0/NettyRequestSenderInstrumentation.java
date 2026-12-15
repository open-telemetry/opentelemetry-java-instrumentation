/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.ASYNC_HANDLER_REQUEST_STATE;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.REQUEST_CONTEXT;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.RESPONSE_FUTURE_REQUEST_CONTEXT;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.currentRequestState;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;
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
import org.asynchttpclient.Request;
import org.asynchttpclient.netty.NettyResponseFuture;

class NettyRequestSenderInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.asynchttpclient.netty.request.NettyRequestSender");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("sendRequest")
            .and(takesArgument(0, named("org.asynchttpclient.Request")))
            .and(takesArgument(1, named("org.asynchttpclient.AsyncHandler")))
            .and(takesArgument(2, named("org.asynchttpclient.netty.NettyResponseFuture")))
            .and(isPublic()),
        getClass().getName() + "$AttachContextAdvice");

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
  public static class AttachContextAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static void attachContext(
        @Advice.Argument(0) Request request,
        @Advice.Argument(2) @Nullable NettyResponseFuture<?> responseFuture) {
      AsyncHttpClientSingletons.ResponseFutureState futureState =
          responseFuture == null ? null : RESPONSE_FUTURE_REQUEST_CONTEXT.get(responseFuture);
      AsyncHandlerRequestState<RequestContext> requestState =
          futureState == null ? null : futureState.get();
      RequestContext requestContext = requestState == null ? null : requestState.get();
      Context context = requestContext != null ? requestContext.getContext() : Context.current();
      REQUEST_CONTEXT.set(request, context);
    }
  }

  @SuppressWarnings("unused")
  public static class MountContextAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope mountContext(@Advice.Argument(0) NettyResponseFuture<?> responseFuture) {
      Request request = responseFuture.getCurrentRequest();
      Context context = REQUEST_CONTEXT.get(request);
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
      AsyncHttpClientSingletons.ResponseFutureState futureState =
          RESPONSE_FUTURE_REQUEST_CONTEXT.get(responseFuture);
      boolean initialFuture = originalFuture == null && futureState == null;
      if (initialFuture) {
        futureState = new AsyncHttpClientSingletons.ResponseFutureState();
        RESPONSE_FUTURE_REQUEST_CONTEXT.set(responseFuture, futureState);
        AsyncHandlerRequestState<RequestContext> currentState = currentRequestState().get();
        if (currentState != null) {
          futureState.attach(currentState);
        }
      }
      AsyncHandlerRequestState<RequestContext> responseFutureState =
          futureState == null ? null : futureState.get();
      RequestContext requestContext =
          responseFutureState == null ? null : responseFutureState.get();
      if (requestContext == null && initialFuture && responseFutureState == null) {
        AsyncHandlerRequestState<RequestContext> handlerState =
            ASYNC_HANDLER_REQUEST_STATE.get(handler);
        RequestContext handlerContext = handlerState == null ? null : handlerState.get();
        requestContext = handlerContext;
      }
      if (requestContext != null) {
        requestContext.setNettyRequest(responseFuture.getNettyRequest());
      }
    }
  }
}
