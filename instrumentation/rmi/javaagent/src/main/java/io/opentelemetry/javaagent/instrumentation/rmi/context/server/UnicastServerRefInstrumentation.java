/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.context.server;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static io.opentelemetry.javaagent.instrumentation.rmi.context.ContextPropagator.propagator;
import static net.bytebuddy.matcher.ElementMatchers.named;

import io.opentelemetry.javaagent.bootstrap.rmi.RmiServerDispatch;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.rmi.Remote;
import java.rmi.server.RemoteCall;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import sun.rmi.server.UnicastServerRef;

public class UnicastServerRefInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("sun.rmi.server.UnicastServerRef");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("dispatch")
            .and(takesArguments(named("java.rmi.Remote"), named("java.rmi.server.RemoteCall"))),
        getClass().getName() + "$DispatchAdvice");
  }

  @SuppressWarnings({"unused", "deprecation"}) // dispatch uses the RemoteCall API.
  public static class DispatchAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static void onEnter(
        @Advice.This UnicastServerRef ref,
        @Advice.Argument(0) Remote target,
        @Advice.Argument(1) RemoteCall call) {
      if (!propagator().isRmiInternalObject(ref.getLiveRef().getObjID())) {
        RmiServerDispatch.setTarget(target, call);
      }
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Argument(1) RemoteCall call) {
      RmiServerDispatch.disarm(call);
    }
  }
}
