/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.server;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.bootstrap.rmi.RmiServerDispatch;
import io.opentelemetry.javaagent.bootstrap.rmi.ThreadLocalContext;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.rmi.Remote;
import java.rmi.server.ObjID;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import sun.rmi.server.UnicastServerRef;

class UnicastServerRefInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("sun.rmi.server.UnicastServerRef");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("dispatch")
            .and(takesArguments(2))
            .and(takesArgument(0, named("java.rmi.Remote")))
            .and(takesArgument(1, named("java.rmi.server.RemoteCall"))),
        getClass().getName() + "$DispatchAdvice");
  }

  @SuppressWarnings("unused")
  public static class DispatchAdvice {
    private static final ObjID REGISTRY_ID = new ObjID(ObjID.REGISTRY_ID);
    private static final ObjID ACTIVATOR_ID = new ObjID(ObjID.ACTIVATOR_ID);
    private static final ObjID DGC_ID = new ObjID(ObjID.DGC_ID);

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static RmiServerDispatch onEnter(
        @Advice.This UnicastServerRef ref, @Advice.Argument(0) Remote target) {
      ObjID id = ref.getLiveRef().getObjID();
      if (REGISTRY_ID.equals(id) || ACTIVATOR_ID.equals(id) || DGC_ID.equals(id)) {
        return null;
      }

      Context parent = ThreadLocalContext.INSTANCE.getAndResetContext();
      return RmiServerDispatch.enter(
          target, parent == null ? Context.current().with(Span.getInvalid()) : parent);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable RmiServerDispatch dispatch) {
      if (dispatch != null) {
        dispatch.exit();
      }
    }
  }
}
