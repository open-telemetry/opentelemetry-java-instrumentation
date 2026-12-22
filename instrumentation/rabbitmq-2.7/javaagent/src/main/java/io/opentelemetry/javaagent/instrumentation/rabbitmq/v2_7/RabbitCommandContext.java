/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rabbitmq.v2_7;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;

final class RabbitCommandContext {

  // Command constructor advice updates this channel span's name and attributes on the same thread,
  // even when a different span is current. This reference does not propagate with OTel context.
  private static final ScopedThreadValue<Span> currentRabbitSpan = new ScopedThreadValue<>();

  static ScopedThreadValue<Span> currentRabbitSpan() {
    return currentRabbitSpan;
  }

  private RabbitCommandContext() {}
}
