/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.context.server;

import static io.opentelemetry.javaagent.instrumentation.rmi.context.ContextPropagator.CONTEXT_CALL_ID;
import static io.opentelemetry.javaagent.instrumentation.rmi.context.ContextPropagator.propagator;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.instrumentation.rmi.context.ContextPayload;
import java.io.IOException;
import java.io.ObjectInput;
import java.rmi.Remote;
import java.rmi.server.RemoteCall;
import javax.annotation.Nullable;
import sun.rmi.server.Dispatcher;
import sun.rmi.transport.Connection;
import sun.rmi.transport.StreamRemoteCall;
import sun.rmi.transport.Target;

/**
 * ContextDispatcher is responsible for handling both initial context propagation check call and
 * following call which carries payload
 *
 * <p>Context propagation check is only expected not to throw any exception, hinting to the client
 * that its communicating with an instrumented server. Non instrumented server would've thrown
 * UnknownObjectException
 *
 * <p>Because caching of the result after first call on a connection, only payload calls are
 * expected
 */
public class ContextDispatcher implements Dispatcher {
  private static final ContextDispatcher contextDispatcher = new ContextDispatcher();
  private static final NoopRemote NOOP_REMOTE = new NoopRemote();
  private static final VirtualField<Connection, Context> PENDING_PARENT =
      VirtualField.find(Connection.class, Context.class);

  public static Target newDispatcherTarget() {
    return new Target(
        NOOP_REMOTE, contextDispatcher, NOOP_REMOTE, CONTEXT_CALL_ID, /* permanent= */ false);
  }

  @Nullable
  public static Context takeParent(Connection connection) {
    Context parent = PENDING_PARENT.get(connection);
    if (parent != null) {
      PENDING_PARENT.set(connection, null);
    }
    return parent;
  }

  @Override
  // Instrumenting deprecated class
  @SuppressWarnings("deprecation")
  public void dispatch(Remote obj, RemoteCall call) throws IOException {
    ObjectInput in = call.getInputStream();
    int operationId = in.readInt();
    in.readLong(); // skip 8 bytes

    Context parent = null;
    if (propagator().isOperationWithPayload(operationId)) {
      ContextPayload payload = ContextPayload.read(in);
      if (payload != null) {
        Context context = payload.extract();
        SpanContext spanContext = Span.fromContext(context).getSpanContext();
        if (spanContext.isValid()) {
          parent = context;
        }
      }
    }

    // send result stream the client is expecting
    call.getResultStream(true);

    // release held streams to allow next call to continue
    call.releaseInputStream();
    call.releaseOutputStream();
    call.done();

    if (parent != null) {
      PENDING_PARENT.set(((StreamRemoteCall) call).getConnection(), parent);
    }
  }

  private static class NoopRemote implements Remote {}
}
