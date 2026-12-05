/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.testing.exporter;

import com.google.auto.service.AutoService;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextStorage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizer;
import io.opentelemetry.sdk.autoconfigure.spi.AutoConfigurationCustomizerProvider;
import javax.annotation.Nullable;

@AutoService(AutoConfigurationCustomizerProvider.class)
public class FiberStorageTestingCustomizer implements AutoConfigurationCustomizerProvider {
  private static final ThreadLocal<Context> attached = new ThreadLocal<>();

  @Override
  public void customize(AutoConfigurationCustomizer customizer) {
    if (Boolean.getBoolean("otel.javaagent.testing.fiber-storage-probe")) {
      ContextStorage.addWrapper(Wrapper::new);
      Context.current();
    }
  }

  public static boolean isBound() {
    return attached.get() == ContextStorage.get().current();
  }

  public static boolean hasAttachedContext() {
    return attached.get() != null;
  }

  private static final class Wrapper implements ContextStorage, AutoCloseable {
    private final ContextStorage delegate;

    private Wrapper(ContextStorage delegate) {
      this.delegate = delegate;
    }

    @Override
    public Scope attach(Context context) {
      Context previous = attached.get();
      Scope scope = delegate.attach(context);
      attached.set(context);
      return () -> {
        scope.close();
        if (previous == null) {
          attached.remove();
        } else {
          attached.set(previous);
        }
      };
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
      if (delegate instanceof AutoCloseable) {
        ((AutoCloseable) delegate).close();
      }
    }
  }
}
