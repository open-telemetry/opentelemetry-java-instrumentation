/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.kafka;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;

// Classes used by multiple instrumentations should be in a bootstrap module to ensure that all
// instrumentations see the same class. Helper classes are injected into each class loader that
// contains an instrumentation that uses them, so instrumentations in different class loaders will
// have separate copies of helper classes.
public final class KafkaClientsConsumerProcessTracing {

  // Kafka types are not visible to the bootstrap class loader.
  private static final ScopedThreadValue<Object> currentFrameworkConsumer =
      new ScopedThreadValue<>();

  public static ScopedThreadValue<Object> currentFrameworkConsumer() {
    return currentFrameworkConsumer;
  }

  private KafkaClientsConsumerProcessTracing() {}
}
