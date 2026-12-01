/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.kafka;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;

public final class KafkaFrameworkPoll {
  // Shared across the isolated framework and client instrumentation helpers.
  private static final ScopedThreadValue<Object> currentConsumer = new ScopedThreadValue<>();

  public static ScopedThreadValue<Object> currentConsumer() {
    return currentConsumer;
  }

  private KafkaFrameworkPoll() {}
}
