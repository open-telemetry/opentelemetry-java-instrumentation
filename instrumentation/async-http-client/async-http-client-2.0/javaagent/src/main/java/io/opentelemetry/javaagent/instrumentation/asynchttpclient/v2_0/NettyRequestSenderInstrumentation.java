/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0;

import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.ASYNC_HANDLER_REQUEST_STATE;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.REQUEST_CONTEXT;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.RESPONSE_FUTURE_REQUEST_CONTEXT;
import static io.opentelemetry.javaagent.instrumentation.asynchttpclient.v2_0.AsyncHttpClientSingletons.getOrCreateResponseFutureRequestState;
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
            .and(returns(named("org.asynchttpclient.netty.NettyResponseFuture"))),
        getClass().getName() + "$RememberNettyRequestAdvice");
  }

  @SuppressWarnings("unused")
  public static class AttachContextAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static void attachContext(
        @Advice.Argument(0) Request request, @Advice.Argument(1) AsyncHandler<?> handler) {
      RequestContext requestContext = ASYNC_HANDLER_REQUEST_CONTEXT.get(handler);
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
    public static void rememberNettyRequest(@Advice.Return NettyResponseFuture<?> responseFuture) {
      AsyncHandlerRequestState<RequestContext> responseFutureState =
          RESPONSE_FUTURE_REQUEST_CONTEXT.get(responseFuture);
      RequestContext requestContext =
          responseFutureState == null ? null : responseFutureState.get();
      if (requestContext == null) {
        AsyncHandlerRequestState<RequestContext> handlerState =
            ASYNC_HANDLER_REQUEST_STATE.get(responseFuture.getAsyncHandler());
        if (handlerState != null) {
          requestContext = handlerState.get();
          if (requestContext != null) {
            if (responseFutureState == null) {
              responseFutureState = getOrCreateResponseFutureRequestState(responseFuture);
            }
            if (responseFutureState.setIfAbsent(requestContext)) {
              requestContext.setResponseFutureState(responseFutureState);
            } else {
              requestContext = responseFutureState.get();
            }
          }
        }
      }
      if (requestContext != null) {
        requestContext.setNettyRequest(responseFuture.getNettyRequest());
      }
    }
  }
}
