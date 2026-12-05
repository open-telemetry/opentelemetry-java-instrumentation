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
  private static final ScopedThreadValue<Integer> currentFiberDepth = new ScopedThreadValue<>();
  private static final ScopedThreadValue<WorkerScopes> currentWorkerScopes =
      new ScopedThreadValue<>();
  private static volatile boolean fibersSeen;
  @Nullable private static volatile ContextStorage workerStorage;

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

  public static ContextStorage wrap(ContextStorage delegate) {
    setWorkerStorage(delegate);
    return new FiberContextStorage(delegate);
  }

  public static void setWorkerStorage(ContextStorage storage) {
    workerStorage = storage;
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
    fiber.addWorkerScope(toAttach);
    if (strict) {
      openScopes.incrementAndGet();
    }
    return scope;
  }

  @Override
  @Nullable
  public Context current() {
    return delegate.current();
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
    private final ContextStorage workerStorage;
    private boolean completed;

    public FiberState(Context inherited) {
      this.inherited = inherited;
      workerStorage = requireNonNull(FiberContextStorage.workerStorage);
    }

    public Activation activate() {
      if (!fibersSeen) {
        fibersSeen = true;
      }
      FiberState previous = currentFiber.get();
      Integer previousDepth = currentFiberDepth.get();
      int depth = previousDepth == null ? 0 : previousDepth;
      if (previous == this && depth > 0) {
        currentFiberDepth.set(depth + 1);
        return new Activation(this, this, depth, true);
      }
      if (previous != null) {
        previous.suspendWorkerScopes();
      }
      if (previous == this) {
        previous = null;
        depth = 0;
      } else if (previous == null || depth == 0) {
        previous = null;
        depth = 0;
      }
      currentFiber.set(this);
      currentFiberDepth.set(1);
      resumeWorkerScopes();
      return new Activation(this, previous, depth, false);
    }

    public static void restore(Activation activation) {
      FiberState current = currentFiber.get();
      Integer depth = currentFiberDepth.get();
      if (activation.nested && current == activation.state && depth != null && depth > 1) {
        currentFiberDepth.set(depth - 1);
        return;
      }
      if (current != null) {
        current.suspendWorkerScopes();
      }
      currentFiber.restore(activation.previous);
      currentFiberDepth.restore(activation.previousDepth == 0 ? null : activation.previousDepth);
      if (activation.previous != null) {
        activation.previous.resumeWorkerScopes();
      }
    }

    public void markCompleted() {
      completed = true;
    }

    public boolean isCompleted() {
      return completed;
    }

    public void discardScopes() {
      suspendWorkerScopes();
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

    private void resumeWorkerScopes() {
      Context inheritedContext = inherited;
      if (inheritedContext == null) {
        return;
      }
      WorkerScopes workerScopes = new WorkerScopes(this);
      currentWorkerScopes.set(workerScopes);
      workerScopes.inherited = attachWorkerContext(inheritedContext);
      List<FiberScope> scopes = new ArrayList<>();
      for (FiberScope scope = top; scope != null; scope = scope.previous) {
        scopes.add(scope);
      }
      for (int i = scopes.size() - 1; i >= 0; i--) {
        Context scopeContext = scopes.get(i).context;
        if (scopeContext != null) {
          workerScopes.scopes.add(attachWorkerContext(scopeContext));
        }
      }
    }

    private void suspendWorkerScopes() {
      WorkerScopes workerScopes = currentWorkerScopes.get();
      if (workerScopes != null && workerScopes.owner == this) {
        workerScopes.close();
        currentWorkerScopes.set(null);
      }
    }

    private void addWorkerScope(Context context) {
      WorkerScopes workerScopes = currentWorkerScopes.get();
      if (workerScopes != null && workerScopes.owner == this) {
        workerScopes.scopes.add(attachWorkerContext(context));
      }
    }

    private void closeWorkerScope() {
      WorkerScopes workerScopes = currentWorkerScopes.get();
      if (workerScopes != null && workerScopes.owner == this) {
        int last = workerScopes.scopes.size() - 1;
        workerScopes.scopes.remove(last).close();
      }
    }

    private Scope attachWorkerContext(Context context) {
      FiberState active = currentFiber.get();
      currentFiber.restore(null);
      try {
        return workerStorage.attach(context);
      } finally {
        currentFiber.restore(active);
      }
    }

    public static final class Activation {
      private final FiberState state;
      @Nullable private final FiberState previous;
      private final int previousDepth;
      private final boolean nested;

      private Activation(
          FiberState state, @Nullable FiberState previous, int previousDepth, boolean nested) {
        this.state = state;
        this.previous = previous;
        this.previousDepth = previousDepth;
        this.nested = nested;
      }
    }
  }

  private static final class WorkerScopes {
    private final FiberState owner;
    private final List<Scope> scopes = new ArrayList<>();
    @Nullable private Scope inherited;

    private WorkerScopes(FiberState owner) {
      this.owner = owner;
    }

    private void close() {
      for (int i = scopes.size() - 1; i >= 0; i--) {
        scopes.get(i).close();
      }
      scopes.clear();
      Scope inheritedScope = inherited;
      inherited = null;
      if (inheritedScope != null) {
        inheritedScope.close();
      }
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
        owner.closeWorkerScope();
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
