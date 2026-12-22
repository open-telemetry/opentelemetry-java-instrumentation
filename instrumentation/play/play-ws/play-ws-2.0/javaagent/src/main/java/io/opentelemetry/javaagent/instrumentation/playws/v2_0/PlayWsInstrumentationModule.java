/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.playws.v2_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.instrumentation.playws.v2_0.PlayWs20Singletons.instrumenter;
import static java.util.Arrays.asList;
import static net.bytebuddy.matcher.ElementMatchers.not;

import com.google.auto.service.AutoService;
import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.instrumentation.playws.common.v1_0.AbstractBootstrapInstrumentation;
import io.opentelemetry.javaagent.instrumentation.playws.common.v1_0.AsyncHttpClientInstrumentation;
import io.opentelemetry.javaagent.instrumentation.playws.common.v1_0.HandlerPublisherInstrumentation;
import java.util.List;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.asm.Advice.AssignReturned.ToArguments.ToArgument;
import net.bytebuddy.matcher.ElementMatcher;
import play.shaded.ahc.org.asynchttpclient.AsyncHandler;
import play.shaded.ahc.org.asynchttpclient.Request;
import play.shaded.ahc.org.asynchttpclient.handler.StreamedAsyncHandler;
import play.shaded.ahc.org.asynchttpclient.ws.WebSocketUpgradeHandler;

@AutoService(InstrumentationModule.class)
public class PlayWsInstrumentationModule extends InstrumentationModule {
  public PlayWsInstrumentationModule() {
    super("play-ws-2.0", "play-ws", "play");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // added in com.typesafe.play:shaded-asynchttpclient 2.0.0
    return hasClassesNamed("play.shaded.ahc.org.asynchttpclient.ClientStats")
        // added in com.typesafe.play:shaded-asynchttpclient 2.1.0, also present in 2.0.5
        .and(
            not(
                hasClassesNamed(
                    "play.shaded.ahc.org.asynchttpclient.netty.channel.CombinedConnectionSemaphore")));
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new AsyncHttpClientInstrumentation(getClass().getName() + "$ClientAdvice"),
        new HandlerPublisherInstrumentation(),
        new AbstractBootstrapInstrumentation());
  }

  @SuppressWarnings("unused")
  public static class ClientAdvice {

    @AssignReturned.ToArguments(@ToArgument(value = 1, index = 1))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object[] methodEnter(
        @Advice.Argument(0) Request request,
        @Advice.Argument(1) AsyncHandler<?> originalAsyncHandler) {
      AsyncHandler<?> asyncHandler = originalAsyncHandler;
      Context parentContext = Context.current();
      if (!instrumenter().shouldStart(parentContext, request)) {
        return new Object[] {null, asyncHandler};
      }
      if (asyncHandler instanceof WebSocketUpgradeHandler) {
        // websocket upgrade handlers aren't supported
        return new Object[] {null, asyncHandler};
      }

      Context context = instrumenter().start(parentContext, request);

      if (asyncHandler instanceof StreamedAsyncHandler) {
        asyncHandler =
            new StreamedAsyncHandlerWrapper<>(
                (StreamedAsyncHandler<?>) asyncHandler, request, context, parentContext);
      } else {
        asyncHandler = new AsyncHandlerWrapper<>(asyncHandler, request, context, parentContext);
      }
      return new Object[] {context, asyncHandler};
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void methodExit(
        @Advice.Argument(0) Request request,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter Object[] enterResult) {
      Context context = (Context) enterResult[0];
      if (context != null && throwable != null) {
        instrumenter().end(context, request, null, throwable);
      }
    }
  }
}
