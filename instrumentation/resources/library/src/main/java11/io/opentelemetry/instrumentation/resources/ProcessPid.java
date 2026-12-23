/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.resources;

import java.lang.management.ManagementFactory;

// The multi-release JAR uses this class in place of the base class on Java 11 and later.
@SuppressWarnings("ClasspathShadowing")
final class ProcessPid {

  static long getPid() {
    return ManagementFactory.getRuntimeMXBean().getPid();
  }

  private ProcessPid() {}
}
