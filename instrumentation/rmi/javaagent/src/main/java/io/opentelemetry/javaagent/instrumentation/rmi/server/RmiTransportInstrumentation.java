/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.server;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.rmi.ContextPayload;
import io.opentelemetry.javaagent.bootstrap.rmi.RmiServerDispatch;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import sun.rmi.transport.Connection;
import sun.rmi.transport.StreamRemoteCall;

class RmiTransportInstrumentation implements TypeInstrumentation {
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
    private static final VirtualField<Connection, ContextPayload> PENDING_PAYLOAD =
        VirtualField.find(Connection.class, ContextPayload.class);

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static RmiServerDispatch onEnter(@Advice.Argument(0) Object call) {
      if (!(call instanceof StreamRemoteCall)) {
        return null;
      }
      Connection connection = ((StreamRemoteCall) call).getConnection();
      ContextPayload payload = PENDING_PAYLOAD.get(connection);
      if (payload != null) {
        PENDING_PAYLOAD.set(connection, null);
      }
      return RmiServerDispatch.enter(payload);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable RmiServerDispatch dispatch) {
      if (dispatch != null) {
        dispatch.exit();
      }
    }
  }
}
