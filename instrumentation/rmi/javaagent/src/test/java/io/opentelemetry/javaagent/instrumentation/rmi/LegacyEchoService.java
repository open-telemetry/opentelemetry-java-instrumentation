/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi;

import io.opentelemetry.javaagent.instrumentation.rmi.RmiTest.Echo;
import io.opentelemetry.javaagent.instrumentation.rmi.RmiTest.EchoService;

// RMI uses the first class that directly implements a remote interface to find the stub and
// skeleton.
public final class LegacyEchoService extends EchoService implements Echo {
  volatile boolean dispatchedBySkeleton;

  @Override
  public Object echo(Object argument) {
    return argument;
  }
}
