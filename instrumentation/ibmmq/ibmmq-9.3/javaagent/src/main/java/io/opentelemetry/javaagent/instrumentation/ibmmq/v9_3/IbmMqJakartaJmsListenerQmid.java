/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.ibmmq.v9_3;

import io.opentelemetry.instrumentation.api.internal.SpanKey;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.instrumentation.ibmmq.common.IbmMqConsumerHolder;
import io.opentelemetry.javaagent.instrumentation.ibmmq.common.IbmMqQmid;
import io.opentelemetry.javaagent.instrumentation.ibmmq.common.IbmMqQmidSupport;
import jakarta.jms.Message;
import jakarta.jms.MessageListener;
import javax.annotation.Nullable;

public class IbmMqJakartaJmsListenerQmid {

  private static final VirtualField<MessageListener, IbmMqConsumerHolder> CONSUMER =
      VirtualField.find(MessageListener.class, IbmMqConsumerHolder.class);

  // Dedicated value type, not String: the generic JMS instrumentation already owns the
  // (Message, String) virtual-field pair, and pairs are shared across modules.
  private static final VirtualField<Message, IbmMqQmid> RECEIVED_QMID =
      VirtualField.find(Message.class, IbmMqQmid.class);

  public static void associate(Object consumer, @Nullable MessageListener listener) {
    if (listener == null) {
      return;
    }
    IbmMqConsumerHolder current;
    IbmMqConsumerHolder next;
    do {
      current = CONSUMER.get(listener);
      if (current != null && current.isAmbiguous()) {
        // Ambiguity is sticky: a third registration on this listener must not resurrect
        // attribution just because it happens to agree with one of the earlier two -- an earlier
        // consumer bound to the queue manager this registration disagreed with can still deliver.
        return;
      }
      next = nextHolder(current, consumer);
      // Registrations can overlap (Spring's concurrency > 1 registers one listener from several
      // threads), so the write is conditional on the association still being the one this
      // decision was based on; otherwise decide again from the newer state.
    } while (!IbmMqConsumerHolder.replace(CONSUMER, listener, current, next));
  }

  private static IbmMqConsumerHolder nextHolder(
      @Nullable IbmMqConsumerHolder current, Object consumer) {
    Object existingConsumer = current == null ? null : current.consumer();
    if (existingConsumer != null && existingConsumer != consumer) {
      // The discriminator is the QMID VALUE, not consumer identity: Spring's
      // DefaultMessageListenerContainer with concurrency greater than 1 legitimately shares one
      // listener bean across several consumer instances on the SAME queue manager, and that
      // common case must keep its attribute, so a mere identity change is not itself ambiguous.
      String existingQmid = IbmMqJakartaJmsQmid.readQmid(existingConsumer);
      String newQmid = IbmMqJakartaJmsQmid.readQmid(consumer);
      if (existingQmid != null && newQmid != null && !existingQmid.equals(newQmid)) {
        return IbmMqConsumerHolder.ambiguous();
      }
    }
    // Stored otherwise, even when the QMID cannot be read right now: overwriting replaces a
    // stale association from a previous registration, and a weak reference to the consumer costs
    // nothing to hold, so a later delivery can retry the read instead of being permanently
    // short-circuited by one failed attempt at registration time.
    return new IbmMqConsumerHolder(consumer);
  }

  public static void captureFromReceive(Object consumer, @Nullable Message message) {
    if (message == null) {
      return;
    }
    String qmid = IbmMqJakartaJmsQmid.readQmid(consumer);
    if (qmid != null) {
      RECEIVED_QMID.set(message, new IbmMqQmid(qmid));
    }
  }

  public static void stamp(@Nullable MessageListener listener, @Nullable Message message) {
    if (listener == null) {
      return;
    }
    // Per-message state wins over the listener association: it is captured at the exact
    // receive() call that produced this message, so it cannot go stale the way the
    // association can (e.g. a listener detached via setMessageListener(null) -- which never
    // clears CONSUMER -- and later driven by a different consumer's receive() call, or a
    // Spring-style container that dispatches via receive() plus direct invocation without ever
    // calling setMessageListener). RECEIVED_QMID is only ever populated from a receive() call
    // on a genuine IBM MQ consumer, so the system value is known here too.
    if (message != null) {
      IbmMqQmid qmid = RECEIVED_QMID.get(message);
      if (qmid != null) {
        IbmMqQmidSupport.stampMessagingSystem(SpanKey.CONSUMER_PROCESS);
        IbmMqQmidSupport.stampMessagingSpan(SpanKey.CONSUMER_PROCESS, qmid.value());
        return;
      }
    }
    IbmMqConsumerHolder holder = CONSUMER.get(listener);
    if (holder == null) {
      return;
    }
    Object consumer = holder.consumer();
    // The provider is known to be IBM MQ even when the queue manager id is not: an ambiguous
    // listener was only seen on IBM MQ consumers, and a live consumer can be checked directly.
    if (holder.isAmbiguous() || IbmMqJakartaJmsQmid.isIbmMq(consumer)) {
      IbmMqQmidSupport.stampMessagingSystem(SpanKey.CONSUMER_PROCESS);
    }
    if (consumer != null) {
      String qmid = IbmMqJakartaJmsQmid.readQmid(consumer);
      if (qmid != null) {
        IbmMqQmidSupport.stampMessagingSpan(SpanKey.CONSUMER_PROCESS, qmid);
      }
    }
  }

  private IbmMqJakartaJmsListenerQmid() {}
}
