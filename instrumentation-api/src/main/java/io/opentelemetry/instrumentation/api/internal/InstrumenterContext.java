/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * Helper class for sharing computed values between different {@link AttributesExtractor}s and
 * {@link SpanNameExtractor} called in the start phase of the {@link Instrumenter}.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class InstrumenterContext {
  private static final ScopedThreadValue<InstrumenterContext> currentInstrumenterContext =
      new ScopedThreadValue<>();

  private final Map<String, Object> map = new HashMap<>();

  private InstrumenterContext() {}

  @SuppressWarnings("unchecked") // we expect the caller to use the same type for a given key
  public static <T> T computeIfAbsent(String key, Function<String, T> function) {
    return (T) get().computeIfAbsent(key, function);
  }

  // visible for testing
  static Map<String, Object> get() {
    InstrumenterContext context = currentInstrumenterContext.get();
    if (context == null) {
      context = new InstrumenterContext();
      currentInstrumenterContext.set(context);
    }
    return context.map;
  }

  /** Hides the enclosing start-phase cache until it is restored after this start completes. */
  @Nullable
  public static InstrumenterContext suspend() {
    return currentInstrumenterContext.set(null);
  }

  public static void restore(@Nullable InstrumenterContext previous) {
    currentInstrumenterContext.restore(previous);
  }

  // only used by tests
  public static void reset() {
    currentInstrumenterContext.restore(null);
  }
}
