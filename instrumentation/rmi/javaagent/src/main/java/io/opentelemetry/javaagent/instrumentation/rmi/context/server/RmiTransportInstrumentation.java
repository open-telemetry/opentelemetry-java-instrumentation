/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.context.server;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.rmi.ContextPayload;
import io.opentelemetry.javaagent.bootstrap.rmi.RmiServerDispatch;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.rmi.server.RemoteCall;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import sun.rmi.transport.Connection;
import sun.rmi.transport.StreamRemoteCall;

public class RmiTransportInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("sun.rmi.transport.Transport");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("serviceCall").and(takesArgument(0, named("java.rmi.server.RemoteCall"))),
        getClass().getName() + "$ServiceCallAdvice");
  }

  @SuppressWarnings({"unused", "deprecation"}) // serviceCall uses the RemoteCall API.
  public static class ServiceCallAdvice {
    private static final VirtualField<Connection, ContextPayload> PENDING_PAYLOAD =
        VirtualField.find(Connection.class, ContextPayload.class);

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static RmiServerDispatch onEnter(@Advice.Argument(0) RemoteCall call) {
      ContextPayload payload = null;
      if (call instanceof StreamRemoteCall) {
        Connection connection = ((StreamRemoteCall) call).getConnection();
        payload = PENDING_PAYLOAD.get(connection);
        if (payload != null) {
          PENDING_PAYLOAD.set(connection, null);
        }
      }
      return RmiServerDispatch.enter(payload, call);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable RmiServerDispatch previous) {
      RmiServerDispatch.exit(previous);
    }
  }
}
