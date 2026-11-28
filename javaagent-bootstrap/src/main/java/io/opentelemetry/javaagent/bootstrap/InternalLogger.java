/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap;

import java.io.PrintStream;
import javax.annotation.Nullable;

public interface InternalLogger {

  /**
   * Selects the logging implementation. Records logged before this call are buffered and replayed
   * into {@code factory}, and loggers obtained before this call start logging through it.
   */
  static void initialize(Factory factory) {
    InternalLoggerFactoryHolder.initialize(factory);
  }

  /**
   * Prints WARN and ERROR records that never reached a logging implementation to {@code out}, then
   * disables logging if none was selected. Meant for agent startup failures.
   */
  static void dumpBufferedLogs(PrintStream out) {
    InternalLoggerFactoryHolder.dumpBufferedLogs(out);
  }

  /**
   * Disables logging and discards buffered records if no logging implementation has been selected.
   * Does nothing once logging has been initialized.
   */
  static void initializeNoopIfNotInitialized() {
    InternalLoggerFactoryHolder.initializeNoopIfNotInitialized();
  }

  static InternalLogger getLogger(String name) {
    return InternalLoggerFactoryHolder.get().create(name);
  }

  boolean isLoggable(Level level);

  void log(Level level, String message, @Nullable Throwable error);

  String name();

  enum Level {
    ERROR,
    WARN,
    INFO,
    DEBUG,
    TRACE
  }

  @FunctionalInterface
  interface Factory {

    InternalLogger create(String name);
  }
}
