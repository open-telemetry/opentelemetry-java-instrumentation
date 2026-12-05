/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.internal.ContextScopeBridge;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import zio.Fiber;

class FiberContext implements ContextScopeBridge.ScopeOwner {
  private static final VirtualField<Fiber.Runtime<?, ?>, FiberContext> RUNTIME_FIBER_CONTEXT =
      VirtualField.find(Fiber.Runtime.class, FiberContext.class);

  private final List<LogicalScope> logicalScopes = new ArrayList<>();
  private Context context;
  private boolean completed;

  private FiberContext(Context context) {
    this.context = context;
  }

  static void capture(Fiber.Runtime<?, ?> fiber) {
    RUNTIME_FIBER_CONTEXT.set(fiber, new FiberContext(Context.current()));
  }

  static void markCompleted(Fiber.Runtime<?, ?> fiber) {
    FiberContext fiberContext = RUNTIME_FIBER_CONTEXT.get(fiber);
    if (fiberContext != null) {
      fiberContext.completed = true;
    }
  }

  @Override
  public Scope attach(Context context) {
    // Only the application API bridge delegates here. Direct shaded scopes, and application
    // storage wrappers above the bridge, remain thread-bound. A logical scope must not outlive
    // an enclosing shaded scope: its closure cannot be observed at this bridge-only seam.
    LogicalScope scope = new LogicalScope(this, Context.current(), context);
    scope.physicalScope = context.makeCurrent();
    logicalScopes.add(scope);
    return scope;
  }

  private static class LogicalScope implements Scope {
    @Nullable private FiberContext owner;
    @Nullable private Context previousContext;
    @Nullable private Context context;
    @Nullable private Scope physicalScope;

    private LogicalScope(FiberContext owner, Context previousContext, Context context) {
      this.owner = owner;
      this.previousContext = previousContext;
      this.context = context;
    }

    @Override
    public void close() {
      FiberContext owner = this.owner;
      if (owner == null || ContextScopeBridge.currentOwner() != owner) {
        return;
      }
      int last = owner.logicalScopes.size() - 1;
      if (last < 0 || owner.logicalScopes.get(last) != this) {
        return;
      }
      // This distinct-context guard does not detect a direct shaded attach of this same context.
      // Such shaded scopes must close in LIFO order; premature close recovery is not supported.
      if (Context.current() != context) {
        return;
      }
      if (physicalScope != null) {
        physicalScope.close();
        physicalScope = null;
      }
      owner.logicalScopes.remove(last);
      this.owner = null;
      previousContext = null;
      context = null;
    }
  }

  static class EvaluationScope {
    private final Fiber.Runtime<?, ?> fiber;
    @Nullable private final FiberContext fiberContext;
    private final Context previousContext;
    private final Scope scope;
    @Nullable private final ContextScopeBridge.ScopeOwner previousOwner;

    static EvaluationScope start(Fiber.Runtime<?, ?> fiber) {
      FiberContext fiberContext = RUNTIME_FIBER_CONTEXT.get(fiber);
      return new EvaluationScope(fiber, fiberContext);
    }

    private EvaluationScope(Fiber.Runtime<?, ?> fiber, @Nullable FiberContext fiberContext) {
      this.fiber = fiber;
      this.fiberContext = fiberContext;
      previousContext = Context.current();
      if (fiberContext == null) {
        scope = Scope.noop();
      } else {
        scope = fiberContext.context.makeCurrent();
        for (LogicalScope logicalScope : fiberContext.logicalScopes) {
          Context context = logicalScope.context;
          if (context != null) {
            // Replay through makeCurrent, not the underlying storage: agent wrappers are
            // thread-bound too, and must observe every attach and close on each worker.
            logicalScope.physicalScope = context.makeCurrent();
          }
        }
      }
      // A custom supervisor can leave a fiber untracked. Hide any enclosing fiber's owner
      // during that evaluation rather than assigning its application scopes to the outer fiber.
      previousOwner = ContextScopeBridge.activate(fiberContext);
    }

    void end(boolean completed) {
      FiberContext fiberContext = this.fiberContext;
      if (fiberContext == null) {
        ContextScopeBridge.restore(previousOwner);
        return;
      }
      Context context =
          fiberContext.logicalScopes.isEmpty()
              ? Context.current()
              : fiberContext.logicalScopes.get(0).previousContext;
      if (context != null) {
        fiberContext.context = context;
      }
      boolean terminal = completed || fiberContext.completed;
      for (int i = fiberContext.logicalScopes.size() - 1; i >= 0; i--) {
        LogicalScope logicalScope = fiberContext.logicalScopes.get(i);
        Scope physicalScope = logicalScope.physicalScope;
        if (physicalScope != null) {
          physicalScope.close();
          logicalScope.physicalScope = null;
        }
      }
      scope.close();
      ContextScopeBridge.restore(previousOwner);
      // A non-null evaluateEffect return is terminal. Supervisor.onEnd is earlier in some
      // releases, before interrupting/awaiting children, and cannot identify final completion.
      // setExitValue also marks terminal state before onSuspend, which can throw on fiber exit.
      if (terminal) {
        for (LogicalScope logicalScope : fiberContext.logicalScopes) {
          logicalScope.owner = null;
          logicalScope.previousContext = null;
          logicalScope.context = null;
        }
        fiberContext.logicalScopes.clear();
        fiberContext.context = Context.root();
        RUNTIME_FIBER_CONTEXT.set(fiber, null);
      }

      // Direct shaded API scopes held across suspension are not logical bridge scopes.
      // Preserve the existing best-effort context restoration for that unsupported usage.
      // See https://github.com/open-telemetry/opentelemetry-java/issues/5303.
      if (Context.current() != previousContext) {
        previousContext.makeCurrent();
      }
    }
  }
}
