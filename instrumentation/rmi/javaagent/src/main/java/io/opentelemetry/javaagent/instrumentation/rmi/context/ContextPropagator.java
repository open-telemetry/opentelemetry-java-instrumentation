/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.context;

import static java.util.logging.Level.FINE;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.rmi.ContextPayload;
import java.io.IOException;
import java.io.ObjectOutput;
import java.rmi.NoSuchObjectException;
import java.rmi.server.ObjID;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import sun.rmi.transport.Connection;
import sun.rmi.transport.StreamRemoteCall;
import sun.rmi.transport.TransportConstants;

public class ContextPropagator {

  private static final Logger logger = Logger.getLogger(ContextPropagator.class.getName());

  private static final VirtualField<Connection, Boolean> KNOWN_CONNECTION =
      VirtualField.find(Connection.class, Boolean.class);

  // Internal RMI object ids that we don't want to trace
  private static final ObjID ACTIVATOR_ID = new ObjID(ObjID.ACTIVATOR_ID);
  private static final ObjID DGC_ID = new ObjID(ObjID.DGC_ID);
  private static final ObjID REGISTRY_ID = new ObjID(ObjID.REGISTRY_ID);

  // RMI object id used to identify agent instrumentation
  public static final ObjID CONTEXT_CALL_ID =
      new ObjID("io.opentelemetry.javaagent.context-call-v2".hashCode());

  // Operation id used for checking context propagation is possible
  // RMI expects these operations to have negative identifier, as positive ones mean legacy
  // precompiled Stubs would be used instead
  private static final int CONTEXT_CHECK_CALL_OPERATION_ID = -1;
  // Second step of context propagation which contains actual payload
  private static final int CONTEXT_PAYLOAD_OPERATION_ID = -2;

  private static final ContextPropagator propagator = new ContextPropagator();

  public static ContextPropagator propagator() {
    return propagator;
  }

  public boolean isRmiInternalObject(ObjID id) {
    return ACTIVATOR_ID.equals(id) || DGC_ID.equals(id) || REGISTRY_ID.equals(id);
  }

  public boolean isOperationWithPayload(int operationId) {
    return operationId == CONTEXT_PAYLOAD_OPERATION_ID;
  }

  public void attemptToPropagateContext(Connection c, Context context) {
    if (checkIfContextCanBePassed(c)) {
      if (!syntheticCall(c, ContextPayload.from(context), CONTEXT_PAYLOAD_OPERATION_ID)) {
        logger.fine("Couldn't send context payload");
      }
    }
  }

  private static boolean checkIfContextCanBePassed(Connection c) {
    Boolean storedResult = KNOWN_CONNECTION.get(c);
    if (storedResult != null) {
      return storedResult;
    }

    boolean result = syntheticCall(c, null, CONTEXT_CHECK_CALL_OPERATION_ID);
    KNOWN_CONNECTION.set(c, result);
    return result;
  }

  /** Returns true when no error happened during call. */
  private static boolean syntheticCall(
      Connection c, @Nullable ContextPayload payload, int operationId) {
    StreamRemoteCall shareContextCall = new StreamRemoteCall(c);
    try {
      c.getOutputStream().write(TransportConstants.Call);

      ObjectOutput out = shareContextCall.getOutputStream();

      CONTEXT_CALL_ID.write(out);

      // call header, part 2 (read by Dispatcher)
      out.writeInt(operationId); // in normal call this is method number (operation index)
      out.writeLong(operationId); // in normal RMI call this holds stub/skeleton hash

      // Payload should be sent only after we make sure we're connected to instrumented server
      //
      // if method is not found by un-instrumented code then writing payload will cause an exception
      // in RMI server - as the payload will be interpreted as another call
      // but it will not be parsed correctly - closing connection
      if (payload != null) {
        payload.write(out);
      }

      try {
        shareContextCall.executeCall();
      } catch (Exception e) {
        Exception ex = shareContextCall.getServerException();
        if (ex != null) {
          if (ex instanceof NoSuchObjectException) {
            return false;
          } else {
            logger.log(FINE, "Server error when executing synthetic call", ex);
          }
        } else {
          logger.log(FINE, "Error executing synthetic call", e);
        }
        return false;
      } finally {
        shareContextCall.done();
      }

    } catch (IOException e) {
      logger.log(FINE, "Communication error executing synthetic call", e);
      return false;
    }
    return true;
  }
}
