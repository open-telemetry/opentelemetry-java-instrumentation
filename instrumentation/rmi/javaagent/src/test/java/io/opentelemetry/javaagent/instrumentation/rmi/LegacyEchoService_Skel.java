/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import java.rmi.Remote;
import java.rmi.UnmarshalException;
import java.rmi.server.Operation;
import java.rmi.server.RemoteCall;
import java.rmi.server.Skeleton;

// RMI requires the legacy Skeleton API and the _Skel suffix.
@SuppressWarnings({"deprecation", "checkstyle:TypeName"})
public final class LegacyEchoService_Skel implements Skeleton {
  @Override
  public Operation[] getOperations() {
    return new Operation[] {new Operation("java.lang.Object echo(java.lang.Object)")};
  }

  @Override
  public void dispatch(Remote target, RemoteCall call, int operation, long hash) throws Exception {
    if (operation >= 0 || hash != LegacyEchoService_Stub.ECHO_HASH) {
      throw new UnmarshalException("expected echo method hash");
    }

    LegacyEchoService service = (LegacyEchoService) target;
    service.dispatchedBySkeleton = true;
    Object argument;
    try {
      argument = call.getInputStream().readObject();
    } finally {
      call.releaseInputStream();
    }
    Context context = service.invocationContext;
    Object result;
    if (context == null) {
      result = service.echo(argument);
    } else {
      try (Scope ignored = context.makeCurrent()) {
        result = service.echo(argument);
      }
    }
    call.getResultStream(true).writeObject(result);
  }
}
