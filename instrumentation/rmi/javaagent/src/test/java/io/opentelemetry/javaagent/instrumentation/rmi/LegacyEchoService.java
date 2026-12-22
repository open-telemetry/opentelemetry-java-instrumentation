/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.javaagent.instrumentation.rmi.RmiTest.Echo;
import io.opentelemetry.javaagent.instrumentation.rmi.RmiTest.EchoService;
import javax.annotation.Nullable;

// RMI uses the first class that directly implements a remote interface to find the stub and
// skeleton.
public final class LegacyEchoService extends EchoService implements Echo {
  static final ContextKey<String> SERVER_VALUE = ContextKey.named("rmi-test");

  volatile boolean dispatchedBySkeleton;
  @Nullable volatile Context invocationContext;

  @Override
  public Object echo(Object argument) {
    return invocationContext == null ? argument : Context.current().get(SERVER_VALUE);
  }
}
