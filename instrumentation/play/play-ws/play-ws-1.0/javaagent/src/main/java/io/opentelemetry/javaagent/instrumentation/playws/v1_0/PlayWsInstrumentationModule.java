/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.playws.v1_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.instrumentation.playws.v1_0.PlayWs10Singletons.instrumenter;
import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.instrumentation.playws.common.v1_0.AsyncHttpClientInstrumentation;
import io.opentelemetry.javaagent.instrumentation.playws.common.v1_0.HandlerPublisherInstrumentation;
import java.util.List;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned.ToArguments.ToArgument;
import net.bytebuddy.matcher.ElementMatcher;
import play.shaded.ahc.org.asynchttpclient.AsyncHandler;
import play.shaded.ahc.org.asynchttpclient.Request;
import play.shaded.ahc.org.asynchttpclient.handler.StreamedAsyncHandler;
import play.shaded.ahc.org.asynchttpclient.ws.WebSocketUpgradeHandler;

@AutoService(InstrumentationModule.class)
public class PlayWsInstrumentationModule extends InstrumentationModule {
  public PlayWsInstrumentationModule() {
    super("play-ws-1.0", "play-ws", "play");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // removed in com.typesafe.play:shaded-asynchttpclient 2.0.0
    return hasClassesNamed("play.shaded.ahc.org.asynchttpclient.HttpResponseHeaders");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new AsyncHttpClientInstrumentation(getClass().getName() + "$ClientAdvice"),
        new HandlerPublisherInstrumentation());
  }

  @SuppressWarnings("unused")
  public static class ClientAdvice {

    public static class AdviceScope {
      private final Context context;
      private final Request request;
      private final AsyncHandler<?> handler;
      private final Scope scope;

      private AdviceScope(
          Context parentContext, Request request, Context context, AsyncHandler<?> handler) {
        this.request = request;
        this.context = context;
        if (handler instanceof StreamedAsyncHandler) {
          this.handler =
              new StreamedAsyncHandlerWrapper<>(
                  (StreamedAsyncHandler<?>) handler, request, context, parentContext);
        } else if (!(handler instanceof WebSocketUpgradeHandler)) {
          // websocket upgrade handlers aren't supported
          this.handler = new AsyncHandlerWrapper<>(handler, request, context, parentContext);
        } else {
          this.handler = handler;
        }
        this.scope = context.makeCurrent();
      }

      @Nullable
      public static AdviceScope start(Request request, AsyncHandler<?> handler) {
        Context parentContext = Context.current();
        if (!instrumenter().shouldStart(parentContext, request)) {
          return null;
        }
        Context context = instrumenter().start(parentContext, request);
        return new AdviceScope(parentContext, request, context, handler);
      }

      public void end(@Nullable Throwable throwable) {
        scope.close();
        if (throwable != null) {
          instrumenter().end(context, request, null, throwable);
        }
      }
    }

    @Advice.AssignReturned.ToArguments(@ToArgument(value = 1, index = 1))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object[] methodEnter(
        @Advice.Argument(0) Request request, @Advice.Argument(1) AsyncHandler<?> asyncHandler) {
      AdviceScope adviceScope = AdviceScope.start(request, asyncHandler);
      if (adviceScope != null) {
        asyncHandler = adviceScope.handler;
      }
      return new Object[] {adviceScope, asyncHandler};
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void methodExit(
        @Advice.Thrown @Nullable Throwable throwable, @Advice.Enter Object[] enterResult) {

      AdviceScope adviceScope = (AdviceScope) enterResult[0];
      if (adviceScope != null) {
        adviceScope.end(throwable);
      }
    }
  }
}
