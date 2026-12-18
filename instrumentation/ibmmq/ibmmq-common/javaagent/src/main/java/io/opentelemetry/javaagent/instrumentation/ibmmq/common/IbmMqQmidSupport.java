/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.ibmmq.common;

import static io.opentelemetry.semconv.incubating.MessagingIncubatingAttributes.MESSAGING_SYSTEM_NAME;
import static java.util.logging.Level.FINE;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.internal.SpanKey;
import java.util.logging.Logger;
import javax.annotation.Nullable;

// Shared by the javax and jakarta variants; references neither client type. Muzzle collects
// references per class, and the two MQ client jars are disjoint, so a leaked reference would fail.
public class IbmMqQmidSupport {

  private static final Logger logger = Logger.getLogger(IbmMqQmidSupport.class.getName());

  // Not yet in the semantic conventions artifact, nor is the "ibm.mq" messaging.system.name value.
  private static final AttributeKey<String> IBM_MQ_QUEUE_MANAGER_ID =
      AttributeKey.stringKey("ibm.mq.queue_manager.id");

  private static final String IBM_MQ_SYSTEM_NAME = "ibm.mq";

  private static final boolean ENABLED =
      DeclarativeConfigUtil.getInstrumentationConfig(GlobalOpenTelemetry.get(), "ibmmq")
          .getBoolean("experimental_span_attributes/development", false);

  public static boolean enabled() {
    return ENABLED;
  }

  // The queue manager identifier is an opaque string that IBM MQ stores in a fixed width field, so
  // the client can return it with trailing padding. Only that padding is removed; the value itself
  // is never parsed or otherwise altered.
  @Nullable
  public static String removeTrailingPadding(@Nullable String qmid) {
    if (qmid == null) {
      return null;
    }
    int end = qmid.length();
    while (end > 0 && (qmid.charAt(end - 1) == ' ' || qmid.charAt(end - 1) == '\0')) {
      end--;
    }
    return end == 0 ? null : qmid.substring(0, end);
  }

  // Resolved via the caller's own SpanKey, never a PRODUCER/CONSUMER_PROCESS/CONSUMER_RECEIVE
  // fallback chain: SpanKey constants are global and shared by every messaging instrumentation, so
  // a fallback can hand back another system's span (e.g. an enclosing Kafka consumer-process span,
  // grabbed only because this call's own producer span happened to be null) and this would then
  // overwrite that unrelated span's messaging.system.name and QMID. Naming the exact key keeps this
  // scoped to the span shape the caller is actually enriching.
  public static void stampMessagingSpan(SpanKey spanKey, String qmid) {
    try {
      Span span = spanKey.fromContextOrNull(Context.current());
      if (span != null && span.isRecording()) {
        span.setAttribute(IBM_MQ_QUEUE_MANAGER_ID, qmid);
      }
    } catch (Throwable t) {
      logger.log(FINE, "Failed to stamp queue manager id on messaging span", t);
    }
  }

  // Replaces the "jms" value the generic JMS instrumentation set. Like the QMID attribute above, it
  // is only written when the caller has checked enabled().
  public static void stampMessagingSystem(SpanKey spanKey) {
    try {
      Span span = spanKey.fromContextOrNull(Context.current());
      if (span != null && span.isRecording()) {
        span.setAttribute(MESSAGING_SYSTEM_NAME, IBM_MQ_SYSTEM_NAME);
      }
    } catch (Throwable t) {
      logger.log(FINE, "Failed to stamp messaging system on messaging span", t);
    }
  }

  private IbmMqQmidSupport() {}
}
