/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap;

import java.io.PrintStream;

final class InternalLoggerFactoryHolder {

  // startup normally logs a handful of records before logging is initialized
  private static final int MAX_BUFFERED_LOGS = 1000;

  // buffers until a logging implementation is selected, then hands out its loggers
  private static final BufferingLoggerFactory loggerFactory =
      new BufferingLoggerFactory(MAX_BUFFERED_LOGS);

  static void initialize(InternalLogger.Factory factory) {
    if (!loggerFactory.claim()) {
      factory
          .create(InternalLogger.class.getName())
          .log(
              InternalLogger.Level.WARN,
              "Developer error: logging system has already been initialized once",
              null);
      return;
    }
    loggerFactory.drainTo(factory);
  }

  static InternalLogger.Factory get() {
    return loggerFactory;
  }

  static void dumpBufferedLogs(PrintStream out) {
    loggerFactory.dumpTo(out, NoopLoggerFactory.INSTANCE);
  }

  static void initializeNoopIfNotInitialized() {
    if (loggerFactory.claim()) {
      loggerFactory.drainTo(NoopLoggerFactory.INSTANCE);
    }
  }

  private InternalLoggerFactoryHolder() {}
}
