/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import static java.util.Collections.unmodifiableMap;

import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Helper class for sharing computed values between different {@link AttributesExtractor}s and
 * {@link SpanNameExtractor} called in the start phase of the {@link Instrumenter}.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class InstrumenterContext {
  private static final ThreadLocal<InstrumenterContext> currentInstrumenterContext =
      new ThreadLocal<>();

  private final Map<String, Object> map = new HashMap<>();

  private InstrumenterContext() {}

  @SuppressWarnings("unchecked") // we expect the caller to use the same type for a given key
  public static <T> T computeIfAbsent(String key, Function<String, T> function) {
    return (T) current().map.computeIfAbsent(key, function);
  }

  // visible for testing
  static Map<String, Object> get() {
    return unmodifiableMap(current().map);
  }

  private static InstrumenterContext current() {
    InstrumenterContext context = currentInstrumenterContext.get();
    if (context == null) {
      context = new InstrumenterContext();
      currentInstrumenterContext.set(context);
    }
    return context;
  }

  public static void reset() {
    currentInstrumenterContext.remove();
  }
}
