/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap;

import static java.util.Collections.emptyList;

import io.opentelemetry.instrumentation.api.internal.GuardedBy;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/**
 * The logger factory in effect before the agent selects a logging implementation. Records are kept
 * in a bounded buffer and replayed into the selected factory once it is known.
 *
 * <p>Loggers handed out by this factory keep working after initialization: they switch to a logger
 * from the selected factory. This matters because {@link PatchLogger} captures its {@link
 * InternalLogger} once, so a {@code static final} logger in a class loaded early would otherwise
 * stay disconnected for the life of the JVM.
 */
final class BufferingLoggerFactory implements InternalLogger.Factory {

  private final Object lock = new Object();
  private final int limit;

  @GuardedBy("lock")
  private final List<BufferedLog> buffer = new ArrayList<>();

  @GuardedBy("lock")
  private int dropped;

  @GuardedBy("lock")
  private boolean claimed;

  // the selected logger threw while the buffer was replayed; what it didn't get stays in the buffer
  // for dumpTo()
  @GuardedBy("lock")
  private boolean replayFailed;

  // written under lock, read without it on the fast path
  @Nullable private volatile InternalLogger.Factory target;

  BufferingLoggerFactory(int limit) {
    this.limit = limit;
  }

  @Override
  public InternalLogger create(String name) {
    InternalLogger.Factory target = this.target;
    if (target != null) {
      return target.create(name);
    }
    return new BufferingLogger(name);
  }

  /** Returns {@code false} if another caller has already started initialization. */
  boolean claim() {
    synchronized (lock) {
      if (claimed) {
        return false;
      }
      claimed = true;
      return true;
    }
  }

  /**
   * Replays the buffer into {@code factory} and routes all later records there. Must be preceded by
   * a successful {@link #claim()}.
   */
  void drainTo(InternalLogger.Factory factory) {
    List<BufferedLog> batch = emptyList();
    int next = 0;
    int replayed = 0;
    // taken from dropped when switching to the target, and given back if reporting it fails
    int droppedCount = 0;
    boolean drained = false;
    try {
      while (true) {
        synchronized (lock) {
          // stop after replaying about a buffer's worth, so that something logging the whole time
          // can't hold up startup; whatever it logged since then is counted as dropped
          if (buffer.isEmpty() || replayed >= limit) {
            // switching to the target in the same critical section as taking the rest of the
            // buffer means no record can be buffered after it
            target = factory;
            droppedCount = dropped + buffer.size();
            dropped = 0;
            buffer.clear();
            break;
          }
          batch = new ArrayList<>(buffer);
          buffer.clear();
          next = 0;
        }
        // logging outside the lock: the selected logger may load classes, and those may log
        // through loggers from this factory, which lands in the buffer and is picked up by the
        // next iteration, so ordering is kept
        for (; next < batch.size(); next++, replayed++) {
          BufferedLog log = batch.get(next);
          InternalLogger logger = factory.create(log.name);
          if (logger.isLoggable(log.level)) {
            logger.log(log.level, log.message, log.error);
          }
        }
      }
      if (droppedCount > 0) {
        InternalLogger logger = factory.create(InternalLogger.class.getName());
        if (logger.isLoggable(InternalLogger.Level.WARN)) {
          logger.log(InternalLogger.Level.WARN, droppedMessage(droppedCount), null);
        }
      }
      drained = true;
    } finally {
      if (!drained) {
        // the selected logger threw: keep what it didn't get and the dropped count for dumpTo(),
        // and send later records to it instead of the buffer
        synchronized (lock) {
          List<BufferedLog> undelivered = new ArrayList<>(batch.subList(next, batch.size()));
          undelivered.addAll(buffer);
          buffer.clear();
          buffer.addAll(undelivered);
          dropped += droppedCount;
          replayFailed = true;
          target = factory;
        }
      }
    }
  }

  /**
   * Prints buffered WARN and ERROR records to {@code out} when startup fails: everything logged so
   * far if initialization hasn't started, in which case later records go to {@code fallback}, or
   * what the selected logger didn't get if replaying into it failed. Does nothing otherwise.
   */
  void dumpTo(PrintStream out, InternalLogger.Factory fallback) {
    List<BufferedLog> copy;
    int droppedCount;
    synchronized (lock) {
      if (!claimed) {
        // switching to the fallback in the same critical section as taking the buffer means no
        // record can be buffered after it and never printed
        claimed = true;
        target = fallback;
      } else if (!replayFailed) {
        return;
      }
      replayFailed = false;
      copy = new ArrayList<>(buffer);
      buffer.clear();
      droppedCount = dropped;
      dropped = 0;
    }
    for (BufferedLog log : copy) {
      if (log.level == InternalLogger.Level.ERROR || log.level == InternalLogger.Level.WARN) {
        out.println("[otel.javaagent] " + log.level + " " + log.name + " - " + log.message);
        if (log.error != null) {
          log.error.printStackTrace(out);
        }
      }
    }
    // dropped records may have included warnings or errors, so always say that some were lost
    if (droppedCount > 0) {
      out.println(
          "[otel.javaagent] WARN "
              + InternalLogger.class.getName()
              + " - "
              + droppedMessage(droppedCount));
    }
  }

  private String droppedMessage(int droppedCount) {
    return "Dropped "
        + droppedCount
        + " log records emitted before logging was initialized (buffer limit "
        + limit
        + ")";
  }

  /**
   * Buffers the record, or returns the factory to log it to if initialization finished in the
   * meantime.
   */
  @Nullable
  private InternalLogger.Factory bufferOrGetTarget(BufferedLog log) {
    synchronized (lock) {
      InternalLogger.Factory target = this.target;
      if (target != null) {
        return target;
      }
      if (buffer.size() >= limit) {
        dropped++;
      } else {
        buffer.add(log);
      }
      return null;
    }
  }

  private final class BufferingLogger implements InternalLogger {

    private final String name;
    @Nullable private volatile InternalLogger delegate;

    private BufferingLogger(String name) {
      this.name = name;
    }

    @Override
    public boolean isLoggable(InternalLogger.Level level) {
      InternalLogger delegate = resolveDelegate();
      // the selected logger's level is unknown yet; filtering happens when the buffer is replayed
      return delegate == null || delegate.isLoggable(level);
    }

    @Override
    public void log(InternalLogger.Level level, String message, @Nullable Throwable error) {
      InternalLogger delegate = resolveDelegate();
      if (delegate == null) {
        InternalLogger.Factory target =
            bufferOrGetTarget(new BufferedLog(name, level, message, error));
        if (target == null) {
          return;
        }
        delegate = target.create(name);
        this.delegate = delegate;
      }
      delegate.log(level, message, error);
    }

    @Override
    public String name() {
      return name;
    }

    @Nullable
    private InternalLogger resolveDelegate() {
      InternalLogger delegate = this.delegate;
      if (delegate != null) {
        return delegate;
      }
      InternalLogger.Factory target = BufferingLoggerFactory.this.target;
      if (target == null) {
        return null;
      }
      delegate = target.create(name);
      this.delegate = delegate;
      return delegate;
    }
  }

  private static final class BufferedLog {
    final String name;
    final InternalLogger.Level level;
    final String message;
    @Nullable final Throwable error;

    BufferedLog(
        String name, InternalLogger.Level level, String message, @Nullable Throwable error) {
      this.name = name;
      this.level = level;
      this.message = message;
      this.error = error;
    }
  }
}
