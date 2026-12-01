/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jms.common.v1_1;

import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType.PROCESS;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetrySignal.PROCESS_DURATION;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetryState.add;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingProcessMetrics;
import io.opentelemetry.instrumentation.api.instrumenter.OperationListener;
import io.opentelemetry.instrumentation.api.instrumenter.OperationMetrics;

final class JmsProcessMetrics {

  private static final ContextKey<Context> DURATION_CONTEXT =
      ContextKey.named("jms-process-duration-context");

  static OperationMetrics create() {
    return meter -> create(MessagingProcessMetrics.get().create(meter));
  }

  // visible for testing
  static OperationListener create(OperationListener duration) {
    return new OperationListener() {
      @Override
      public Context onStart(Context context, Attributes startAttributes, long startNanos) {
        // A nested Process operation needs its own duration even if the parent context already
        // marks process duration as recorded. Keep the span for exemplars.
        Context durationContext = Span.fromContext(context).storeInContext(Context.root());
        // Delegating this callback to a framework must not start another duration measurement.
        return add(
            context.with(
                DURATION_CONTEXT, duration.onStart(durationContext, startAttributes, startNanos)),
            PROCESS,
            PROCESS_DURATION);
      }

      @Override
      public void onEnd(Context context, Attributes endAttributes, long endNanos) {
        Context durationContext = context.get(DURATION_CONTEXT);
        if (durationContext == null) {
          return;
        }
        duration.onEnd(durationContext, endAttributes, endNanos);
      }
    };
  }

  private JmsProcessMetrics() {}
}
