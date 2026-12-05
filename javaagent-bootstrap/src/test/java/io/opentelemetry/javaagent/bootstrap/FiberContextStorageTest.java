/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap;

import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.logging.Level.FINE;
import static java.util.logging.Level.WARNING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.ContextStorage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.bootstrap.FiberContextStorage.FiberState;
import io.opentelemetry.javaagent.bootstrap.FiberContextStorage.FiberState.Activation;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class FiberContextStorageTest {

  private static final ContextKey<String> KEY = ContextKey.named("test");
  private static final Logger logger = Logger.getLogger(FiberContextStorage.class.getName());

  private final List<LogRecord> records = new ArrayList<>();
  private final Handler handler =
      new Handler() {
        @Override
        public void publish(LogRecord record) {
          records.add(record);
        }

        @Override
        public void flush() {}

        @Override
        public void close() {}
      };
  private Level previousLevel;

  @BeforeEach
  void captureLogs() {
    previousLevel = logger.getLevel();
    logger.setLevel(FINE);
    logger.addHandler(handler);
  }

  @AfterEach
  void restoreLogger() {
    logger.removeHandler(handler);
    logger.setLevel(previousLevel);
  }

  @Test
  void strictInvalidClosesPreserveTheOwningFiberStack() throws Exception {
    FiberContextStorage storage = newStorage(ContextStorage.defaultStorage(), true);
    Context base = Context.root().with(KEY, "base");
    FiberState owner = new FiberState(base);
    Activation previous = owner.activate();
    try (Scope outer = storage.attach(base)) {
      Context child = base.with(KEY, "child");
      try (Scope inner = storage.attach(child)) {
        assertThatThrownBy(outer::close)
            .hasMessage("Fiber context scopes must be closed in reverse order");
        assertThat(storage.current()).isSameAs(child);

        Activation otherPrevious = new FiberState(base).activate();
        try {
          assertThatThrownBy(inner::close)
              .hasMessage("Fiber context scope closed by a different fiber");
          assertThat(storage.current()).isSameAs(base);
        } finally {
          FiberState.restore(otherPrevious);
        }
        assertThat(storage.current()).isSameAs(child);
      }
      assertThat(storage.current()).isSameAs(base);
    } finally {
      FiberState.restore(previous);
    }
    storage.close();
  }

  @Test
  void nonStrictInvalidClosesLogAndDoNotChangeContext() throws Exception {
    FiberContextStorage storage = newStorage(ContextStorage.defaultStorage(), false);
    Context base = Context.root().with(KEY, "base");
    Context outerContext = base.with(KEY, "outer");
    Context innerContext = base.with(KEY, "inner");
    FiberState state = new FiberState(base);
    Activation previous = state.activate();
    try (Scope outer = storage.attach(outerContext);
        Scope inner = storage.attach(innerContext)) {
      outer.close();
      assertThat(storage.current()).isSameAs(innerContext);

      Activation otherPrevious = new FiberState(base).activate();
      try {
        inner.close();
        assertThat(storage.current()).isSameAs(base);
      } finally {
        FiberState.restore(otherPrevious);
      }
      assertThat(storage.current()).isSameAs(innerContext);
      inner.close();
      assertThat(storage.current()).isSameAs(outerContext);
    } finally {
      FiberState.restore(previous);
    }

    assertThat(records).allMatch(record -> record.getLevel() == FINE);
    assertThat(records)
        .extracting(LogRecord::getMessage)
        .containsExactly(
            "Fiber context scopes must be closed in reverse order. Ignoring the call.",
            "Fiber context scope closed by a different fiber. Ignoring the call.");
    storage.close();
  }

  @Test
  void nonStrictSameContextAttachRefreshesAndRestoresWorkerWrapper() throws Exception {
    ThreadLocalContextStorage wrapper =
        new ThreadLocalContextStorage(ContextStorage.defaultStorage());
    FiberContextStorage storage = newStorage(wrapper, false);
    Context inherited = Context.root().with(KEY, "inherited");
    Context stale = Context.root().with(KEY, "stale");
    Activation previous = new FiberState(inherited).activate();
    try {
      ThreadLocalContextStorage.ATTACHED.set(stale);
      try (Scope ignored = storage.attach(inherited)) {
        assertThat(storage.current()).isSameAs(inherited);
        assertThat(wrapper.current()).isSameAs(inherited);
      }
      assertThat(wrapper.current()).isSameAs(stale);
      ThreadLocalContextStorage.ATTACHED.set(inherited);
    } finally {
      FiberState.restore(previous);
    }
    storage.close();
  }

  @Test
  void explicitCloseDetectsSuspendedScopesAndCompletionReportsOpeningSites() throws Exception {
    ContextStorage delegate = ContextStorage.defaultStorage();
    FiberContextStorage storage = newStorage(delegate, true);
    FiberState fiber = new FiberState(Context.root());
    Activation previous = fiber.activate();
    Scope open;
    try {
      open = storage.attach(Context.root().with(KEY, "open"));
    } finally {
      FiberState.restore(previous);
    }
    try (Scope worker = storage.attach(Context.root().with(KEY, "worker"))) {
      assertThat(storage.current()).isSameAs(delegate.current());
      assertThatThrownBy(storage::close).isInstanceOf(AssertionError.class);
      assertThat(records).isEmpty();

      fiber.discardScopes();
      assertThat(records)
          .singleElement()
          .satisfies(record -> {
            assertThat(record.getLevel()).isEqualTo(WARNING);
            assertThat(record.getThrown()).hasMessage("Scope opened here");
            assertThat(record.getThrown().getStackTrace())
                .anyMatch(frame ->
                    frame
                        .getMethodName()
                        .equals(
                            "explicitCloseDetectsSuspendedScopesAndCompletionReportsOpeningSites"));
          });
      open.close();
      assertThat(storage.current()).isSameAs(delegate.current());
    }
    storage.close();
  }

  @Test
  void workerWrapperStateIsRestoredAndReboundWithFiberScopes() throws Exception {
    ThreadLocalContextStorage wrapper =
        new ThreadLocalContextStorage(ContextStorage.defaultStorage());
    FiberContextStorage storage = newStorage(wrapper, true);
    Context inheritedA = Context.root().with(KEY, "inherited-a");
    Context openA = inheritedA.with(KEY, "open-a");
    Context inheritedB = Context.root().with(KEY, "inherited-b");
    FiberState fiberA = new FiberState(inheritedA);
    FiberState fiberB = new FiberState(inheritedB);
    ExecutorService workerA = Executors.newSingleThreadExecutor();
    ExecutorService workerB = Executors.newSingleThreadExecutor();
    Scope[] openScope = new Scope[1];
    Context workerAContext = Context.root().with(KEY, "worker-a");
    Context workerBContext = Context.root().with(KEY, "worker-b");
    try {
      workerA
          .submit(() -> {
            try (Scope ignored = wrapper.attach(workerAContext)) {
              Activation previous = fiberA.activate();
              try {
                assertThat(storage.current()).isSameAs(inheritedA);
                assertThat(wrapper.current()).isSameAs(inheritedA);
                openScope[0] = storage.attach(openA);
                assertThat(storage.current()).isSameAs(openA);
                assertThat(wrapper.current()).isSameAs(openA);
                Activation nested = fiberA.activate();
                try {
                  assertThat(storage.current()).isSameAs(openA);
                  assertThat(wrapper.current()).isSameAs(openA);
                } finally {
                  FiberState.restore(nested);
                }
              } finally {
                FiberState.restore(previous);
              }
              assertThat(wrapper.current()).isSameAs(workerAContext);

              previous = fiberB.activate();
              try {
                assertThat(storage.current()).isSameAs(inheritedB);
                assertThat(wrapper.current()).isSameAs(inheritedB);
              } finally {
                FiberState.restore(previous);
              }
              assertThat(wrapper.current()).isSameAs(workerAContext);
            }
          })
          .get(10, SECONDS);

      workerB
          .submit(() -> {
            try (Scope ignored = wrapper.attach(workerBContext)) {
              Activation previous = fiberA.activate();
              try {
                assertThat(storage.current()).isSameAs(openA);
                assertThat(wrapper.current()).isSameAs(openA);
                openScope[0].close();
                assertThat(storage.current()).isSameAs(inheritedA);
                assertThat(wrapper.current()).isSameAs(inheritedA);
              } finally {
                FiberState.restore(previous);
              }
              assertThat(wrapper.current()).isSameAs(workerBContext);
            }
          })
          .get(10, SECONDS);
    } finally {
      workerA.shutdownNow();
      workerB.shutdownNow();
      assertThat(workerA.awaitTermination(10, SECONDS)).isTrue();
      assertThat(workerB.awaitTermination(10, SECONDS)).isTrue();
    }
    storage.close();
  }

  private static FiberContextStorage newStorage(ContextStorage delegate, boolean strict) {
    FiberContextStorage storage = new FiberContextStorage(delegate, strict);
    FiberContextStorage.setWorkerStorage(delegate);
    return storage;
  }

  private static final class ThreadLocalContextStorage implements ContextStorage {

    private static final ThreadLocal<Context> ATTACHED = new ThreadLocal<>();

    private final ContextStorage delegate;

    private ThreadLocalContextStorage(ContextStorage delegate) {
      this.delegate = delegate;
    }

    @Override
    public Scope attach(Context toAttach) {
      Context previous = ATTACHED.get();
      ATTACHED.set(toAttach);
      return () -> {
        if (previous == null) {
          ATTACHED.remove();
        } else {
          ATTACHED.set(previous);
        }
      };
    }

    @Override
    public Context current() {
      Context context = ATTACHED.get();
      return context == null ? delegate.current() : context;
    }

    @Override
    public Context root() {
      return delegate.root();
    }
  }
}
