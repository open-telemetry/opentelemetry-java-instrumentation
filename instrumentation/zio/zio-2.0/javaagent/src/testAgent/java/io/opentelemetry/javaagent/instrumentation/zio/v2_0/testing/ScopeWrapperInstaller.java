/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0.testing;

import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextStorage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizer;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizerProvider;
import javax.annotation.Nullable;

public class ScopeWrapperInstaller implements AutoConfigurationCustomizerProvider {
  private static final ThreadLocal<Boolean> SAME_CONTEXT_NESTING = new ThreadLocal<>();

  @Override
  public void customize(AutoConfigurationCustomizer customizer) {
    ContextStorage.addWrapper(storage -> new WorkerWrapper(storage, "one"));
    ContextStorage.addWrapper(storage -> new WorkerWrapper(storage, "two"));
  }

  private static class WorkerWrapper implements ContextStorage {
    private final ContextStorage delegate;
    private final String name;

    private WorkerWrapper(ContextStorage delegate, String name) {
      this.delegate = delegate;
      this.name = name;
    }

    @Override
    public Scope attach(Context context) {
      Thread worker = Thread.currentThread();
      String previous = worker.getName();
      String marker = Baggage.fromContext(context).getEntryValue("zio-wrapper");
      String attached = marker == null ? previous : previous + "|" + name + "=" + marker;
      worker.setName(attached);
      Scope scope = delegate.attach(context);
      if ("same-context".equals(marker)
          && "one".equals(name)
          && !Boolean.TRUE.equals(SAME_CONTEXT_NESTING.get())) {
        SAME_CONTEXT_NESTING.set(true);
        try (Scope ignored = Context.current().makeCurrent()) {
          // Exercise a same-context shaded attach inside the installed wrapper chain.
        } finally {
          SAME_CONTEXT_NESTING.remove();
        }
      }
      return () -> {
        if (Thread.currentThread() != worker) {
          throw new IllegalStateException("Agent wrapper scope closed on the wrong worker");
        }
        scope.close();
        if (!worker.getName().equals(attached)) {
          throw new IllegalStateException("Agent wrapper scopes closed in the wrong order");
        }
        worker.setName(previous);
      };
    }

    @Override
    @Nullable
    public Context current() {
      return delegate.current();
    }
  }
}
