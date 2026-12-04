/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap;

import static java.util.Objects.requireNonNull;
import static java.util.logging.Level.FINE;
import static java.util.logging.Level.WARNING;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextStorage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.annotation.Nullable;

/** Agent context storage for instrumented fiber evaluations. */
public final class FiberContextStorage implements ContextStorage, AutoCloseable {

  private static final Logger logger = Logger.getLogger(FiberContextStorage.class.getName());
  private static final ScopedThreadValue<FiberState> currentFiber = new ScopedThreadValue<>();
  private static volatile boolean fibersSeen;

  private final ContextStorage delegate;
  private final boolean strict;
  private final AtomicInteger openScopes = new AtomicInteger();

  public FiberContextStorage(ContextStorage delegate) {
    this(
        delegate,
        Boolean.getBoolean(ContextStorage.class.getPackage().getName() + ".enableStrictContext"));
  }

  FiberContextStorage(ContextStorage delegate, boolean strict) {
    this.delegate = delegate;
    this.strict = strict;
  }

  @Override
  public Scope attach(Context toAttach) {
    FiberState fiber = activeFiber();
    if (fiber == null) {
      return delegate.attach(toAttach);
    }
    if (!strict && toAttach == fiber.context()) {
      return Scope.noop();
    }
    FiberScope scope = new FiberScope(fiber, toAttach);
    fiber.top = scope;
    if (strict) {
      openScopes.incrementAndGet();
    }
    return scope;
  }

  @Override
  @Nullable
  public Context current() {
    FiberState fiber = activeFiber();
    return fiber == null ? delegate.current() : fiber.context();
  }

  @Override
  public Context root() {
    return delegate.root();
  }

  @Override
  public void close() throws Exception {
    int count = openScopes.get();
    if (count != 0) {
      throw new AssertionError("Fiber context scopes were not closed: " + count);
    }
    if (delegate instanceof AutoCloseable) {
      ((AutoCloseable) delegate).close();
    }
  }

  @Nullable
  private static FiberState activeFiber() {
    return fibersSeen ? currentFiber.get() : null;
  }

  public static final class FiberState {
    @Nullable private Context inherited;
    @Nullable private FiberScope top;
    private boolean completed;

    public FiberState(Context inherited) {
      this.inherited = inherited;
    }

    @Nullable
    public FiberState activate() {
      if (!fibersSeen) {
        fibersSeen = true;
      }
      return currentFiber.set(this);
    }

    public static void restore(@Nullable FiberState previous) {
      currentFiber.restore(previous);
    }

    public void markCompleted() {
      completed = true;
    }

    public boolean isCompleted() {
      return completed;
    }

    public void discardScopes() {
      inherited = null;
      List<Throwable> openingSites = null;
      while (top != null) {
        FiberScope scope = top;
        top = scope.previous;
        Throwable openingSite = scope.release();
        if (openingSite != null) {
          if (openingSites == null) {
            openingSites = new ArrayList<>();
          }
          openingSites.add(openingSite);
        }
      }
      if (openingSites != null) {
        for (Throwable openingSite : openingSites) {
          log(WARNING, "Fiber completed with an open OpenTelemetry context scope", openingSite);
        }
      }
    }

    private Context context() {
      FiberScope scope = top;
      return requireNonNull(scope == null ? inherited : scope.context);
    }
  }

  private final class FiberScope implements Scope {
    private final FiberState owner;
    @Nullable private volatile Context context;
    @Nullable private FiberScope previous;
    @Nullable private Throwable openingSite;

    private FiberScope(FiberState owner, Context context) {
      this.owner = owner;
      this.context = context;
      previous = owner.top;
      openingSite = strict ? new Throwable("Scope opened here") : null;
    }

    @Override
    public void close() {
      if (context == null) {
        return;
      }
      if (activeFiber() != owner) {
        invalidClose("Fiber context scope closed by a different fiber");
      } else if (owner.top != this) {
        invalidClose("Fiber context scopes must be closed in reverse order");
      } else {
        owner.top = previous;
        release();
      }
    }

    @Nullable
    private Throwable release() {
      Throwable site = openingSite;
      openingSite = null;
      previous = null;
      context = null;
      if (site != null) {
        openScopes.decrementAndGet();
      }
      return site;
    }

    private void invalidClose(String message) {
      if (strict) {
        throw new IllegalStateException(message);
      }
      log(FINE, message + ". Ignoring the call.", null);
    }
  }

  private static void log(Level level, String message, @Nullable Throwable thrown) {
    try {
      logger.log(level, message, thrown);
    } catch (RuntimeException ignored) {
      // Application log handlers must not change scope-close behavior.
    }
  }
}
