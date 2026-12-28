/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.context.server;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.javaagent.bootstrap.rmi.RmiServerDispatch;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import sun.rmi.transport.StreamRemoteCall;

public class StreamRemoteCallInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("sun.rmi.transport.StreamRemoteCall");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("releaseInputStream").and(takesArguments(0)),
        getClass().getName() + "$ReleaseInputAdvice");
    transformer.applyAdviceToMethod(
        named("getResultStream").and(takesArguments(boolean.class)),
        getClass().getName() + "$ResultStreamAdvice");
  }

  @SuppressWarnings("unused")
  public static class ReleaseInputAdvice {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.This StreamRemoteCall call) {
      RmiServerDispatch.inputReleased(call);
    }
  }

  @SuppressWarnings("unused")
  public static class ResultStreamAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static void onEnter(@Advice.This StreamRemoteCall call) {
      RmiServerDispatch.disarm(call);
    }
  }
}
