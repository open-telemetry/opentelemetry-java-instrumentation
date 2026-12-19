/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import static java.util.Collections.emptyMap;

import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * Helper class for sharing computed values between different {@link AttributesExtractor}s and
 * {@link SpanNameExtractor} called in the start phase of the {@link Instrumenter}. Values are not
 * cached here outside a start.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class InstrumenterContext {
  // Marks an active start without allocating a cache until an extractor needs one.
  private static final InstrumenterContext EMPTY = new InstrumenterContext(emptyMap());
  private static final ThreadLocal<InstrumenterContext> currentInstrumenterContext =
      new ThreadLocal<>();

  private final Map<String, Object> map;

  private InstrumenterContext(Map<String, Object> map) {
    this.map = map;
  }

  /** Installs fresh start-phase state and returns the previous state to restore afterward. */
  @Nullable
  public static InstrumenterContext start() {
    InstrumenterContext previous = currentInstrumenterContext.get();
    currentInstrumenterContext.set(EMPTY);
    return previous;
  }

  public static void restore(@Nullable InstrumenterContext previous) {
    if (previous == null) {
      currentInstrumenterContext.remove();
    } else {
      currentInstrumenterContext.set(previous);
    }
  }

  @SuppressWarnings("unchecked") // we expect the caller to use the same type for a given key
  public static <T> T computeIfAbsent(String key, Function<String, T> function) {
    InstrumenterContext context = currentInstrumenterContext.get();
    if (context == null) {
      return function.apply(key);
    }
    if (context == EMPTY) {
      context = new InstrumenterContext(new HashMap<>());
      currentInstrumenterContext.set(context);
    }
    return (T) context.map.computeIfAbsent(key, function);
  }
}
