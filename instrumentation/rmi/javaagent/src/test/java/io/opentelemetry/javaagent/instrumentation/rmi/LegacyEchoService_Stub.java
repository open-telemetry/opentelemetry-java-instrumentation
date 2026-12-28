/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi;

import io.opentelemetry.javaagent.instrumentation.rmi.RmiTest.Echo;
import java.lang.reflect.Method;
import java.rmi.RemoteException;
import java.rmi.UnexpectedException;
import java.rmi.server.RemoteRef;
import java.rmi.server.RemoteStub;

// RMI requires the legacy RemoteStub API and the _Stub suffix.
@SuppressWarnings({"deprecation", "checkstyle:TypeName"})
public final class LegacyEchoService_Stub extends RemoteStub implements Echo {
  private static final long serialVersionUID = 1L;
  static final long ECHO_HASH = -8016703795654786876L;
  private static final Method ECHO_METHOD;

  static {
    try {
      ECHO_METHOD = Echo.class.getMethod("echo", Object.class);
    } catch (NoSuchMethodException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  public LegacyEchoService_Stub(RemoteRef ref) {
    super(ref);
  }

  @Override
  public Object echo(Object argument) throws RemoteException {
    try {
      return ref.invoke(this, ECHO_METHOD, new Object[] {argument}, ECHO_HASH);
    } catch (RuntimeException | RemoteException e) {
      throw e;
    } catch (Exception e) {
      throw new UnexpectedException("unexpected checked exception", e);
    }
  }
}
