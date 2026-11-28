/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.logging.application;

import static java.util.Collections.unmodifiableList;

import io.opentelemetry.instrumentation.api.internal.GuardedBy;
import io.opentelemetry.javaagent.bootstrap.InternalLogger;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

final class InMemoryLogStore {

  private final Object lock = new Object();

  @GuardedBy("lock")
  private final ArrayList<InMemoryLog> inMemoryLogs = new ArrayList<>();

  private final int limit;

  @Nullable private InternalLogger.Factory applicationLoggerFactory;

  InMemoryLogStore(int limit) {
    this.limit = limit;
  }

  void write(InMemoryLog log) {
    InternalLogger.Factory factory;
    synchronized (lock) {
      // redirect to application logging system if it is already set up
      // this is here to ensure that we don't lose any logs when switching from in memory to
      // application logging
      if (applicationLoggerFactory == null) {
        // just drop the log if hit the limit
        if (limit >= 0 && inMemoryLogs.size() >= limit) {
          return;
        }
        inMemoryLogs.add(log);
        return;
      }
      factory = applicationLoggerFactory;
    }
    factory.create(log.name()).log(log.level(), log.message(), log.error());
  }

  void flush(InternalLogger.Factory applicationLoggerFactory) {
    List<InMemoryLog> copy;
    synchronized (lock) {
      copy = new ArrayList<>(inMemoryLogs);
      inMemoryLogs.clear();
    }

    // calling the application logging system may cause additional classes to be loaded, and this
    // will cause more logs to be added to this store - we need to work on a copy here to avoid a
    // ConcurrentModificationException
    for (InMemoryLog log : copy) {
      applicationLoggerFactory.create(log.name()).log(log.level(), log.message(), log.error());
    }
  }

  void setApplicationLoggerFactory(InternalLogger.Factory applicationLoggerFactory) {
    synchronized (lock) {
      this.applicationLoggerFactory = applicationLoggerFactory;
    }
  }

  int currentSize() {
    synchronized (lock) {
      return inMemoryLogs.size();
    }
  }

  void freeMemory() {
    synchronized (lock) {
      inMemoryLogs.clear();
      inMemoryLogs.trimToSize();
    }
  }

  void dump(PrintStream out) {
    // make a copy to avoid ConcurrentModificationException in case some other thread writes a log
    for (InMemoryLog log : copyLogs()) {
      log.dump(out);
    }
  }

  // visible for tests
  List<InMemoryLog> copyLogs() {
    synchronized (lock) {
      return unmodifiableList(new ArrayList<>(inMemoryLogs));
    }
  }
}
