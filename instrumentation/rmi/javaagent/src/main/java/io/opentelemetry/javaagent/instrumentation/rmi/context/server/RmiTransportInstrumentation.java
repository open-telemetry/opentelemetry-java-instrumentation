/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.context.server;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.bootstrap.rmi.ThreadLocalContext;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import sun.rmi.transport.StreamRemoteCall;

public class RmiTransportInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("sun.rmi.transport.Transport");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("serviceCall").and(takesArguments(1)), getClass().getName() + "$ServiceCallAdvice");
  }

  @SuppressWarnings("unused")
  public static class ServiceCallAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Context onEnter(@Advice.Argument(0) Object call) {
      Context previous = ThreadLocalContext.INSTANCE.getAndResetContext();
      if (call instanceof StreamRemoteCall) {
        StreamRemoteCall streamCall = (StreamRemoteCall) call;
        ThreadLocalContext.INSTANCE.set(ContextDispatcher.takeParent(streamCall.getConnection()));
      }
      return previous;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable Context previous) {
      ThreadLocalContext.INSTANCE.set(previous);
    }
  }
}
