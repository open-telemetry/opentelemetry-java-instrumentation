/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.ibmmq.v9_3;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import com.ibm.msg.client.jakarta.jms.JmsReadablePropertyContext;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.internal.SpanKey;
import jakarta.jms.Message;
import jakarta.jms.MessageListener;
import java.lang.reflect.Proxy;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class IbmMqJakartaJmsListenerQmidTest {

  @Test
  void listenerAssociationRetriesAfterUnavailableFirstRead() {
    // proves that a listener whose first
    // stamp()-time readQmid() attempt comes up empty is not permanently locked out -- a later
    // delivery must retry the read and can still succeed. Do not collapse this back to a single
    // stamp() call asserting reads() == 1: that only proves a read happens once, never that a
    // failed read is retried on the NEXT delivery instead of caching the failure.
    FlakyPropertyContext consumer = new FlakyPropertyContext("QMID");
    CountingListener listener = new CountingListener(new CountDownLatch(1));

    // associate() only stores the (weak) consumer reference; it must never itself read the QMID.
    IbmMqJakartaJmsListenerQmid.associate(consumer, listener);
    assertThat(consumer.reads()).isZero();

    // First delivery: the fake's first read returns null, simulating an unavailable QMID.
    IbmMqJakartaJmsListenerQmid.stamp(listener, null);
    assertThat(consumer.reads()).isEqualTo(1);

    // Second delivery: the fake now returns the real QMID. Load-bearing assertion: the listener
    // is enriched on this later delivery even though its first read failed, proving the retry.
    IbmMqJakartaJmsListenerQmid.stamp(listener, null);

    assertThat(consumer.reads()).isEqualTo(2);
  }

  @Test
  void messageKeyedQmidTakesPrecedenceOverStaleListenerAssociation() {
    // the message-keyed QMID captured by receive()
    // must win over the listener's own consumer association, even though that association is
    // still present -- it can go stale in a way the message-keyed value cannot. For example: a
    // listener detached via setMessageListener(null) (which never clears CONSUMER, by design, so
    // a later delivery can retry a failed read) and afterwards driven by a different consumer's
    // receive() call, or a Spring-style container that dispatches via receive() plus direct
    // invocation without ever calling setMessageListener at all. If precedence regressed back to
    // consulting CONSUMER first, this would observe a read on the stale consumer below.
    AtomicInteger staleReads = new AtomicInteger();
    AtomicInteger receiveReads = new AtomicInteger();
    Object staleConsumer = fixedQmidConsumer("STALE_QMID", staleReads);
    Object receiveConsumer = fixedQmidConsumer("RECEIVE_QMID", receiveReads);
    CountingListener listener = new CountingListener(new CountDownLatch(1));
    Message message = fakeMessage();

    IbmMqJakartaJmsListenerQmid.associate(staleConsumer, listener);
    IbmMqJakartaJmsListenerQmid.captureFromReceive(receiveConsumer, message);
    assertThat(receiveReads.get()).isEqualTo(1);

    IbmMqJakartaJmsListenerQmid.stamp(listener, message);

    // Load-bearing: the stale consumer must never be read once message-keyed state exists.
    assertThat(staleReads.get()).isZero();
  }

  @Test
  void listenerAssociationBecomesAmbiguousAcrossDifferentQueueManagers() {
    // A unit-level check: a listener bean legitimately shared by Spring's
    // DefaultMessageListenerContainer across several consumers on the SAME queue manager must
    // keep its attribute (that case is exercised elsewhere), but two consumers on DIFFERENT queue
    // managers must poison the association instead of letting the second writer silently
    // overwrite the first, since a delivery driven by the first consumer would then be stamped
    // with the second consumer's QMID.
    AtomicInteger readsA = new AtomicInteger();
    AtomicInteger readsB = new AtomicInteger();
    Object consumerA = fixedQmidConsumer("QMID_A", readsA);
    Object consumerB = fixedQmidConsumer("QMID_B", readsB);
    CountingListener listener = new CountingListener(new CountDownLatch(1));

    IbmMqJakartaJmsListenerQmid.associate(consumerA, listener);
    assertThat(readsA.get()).isZero();

    IbmMqJakartaJmsListenerQmid.associate(consumerB, listener);
    assertThat(readsA.get()).isEqualTo(1);
    assertThat(readsB.get()).isEqualTo(1);

    IbmMqJakartaJmsListenerQmid.stamp(listener, null);

    // Load-bearing: stamp() must never read either fake once the association is ambiguous --
    // neither counter advances beyond its associate-time value, so no QMID could have been
    // stamped.
    assertThat(readsA.get()).isEqualTo(1);
    assertThat(readsB.get()).isEqualTo(1);
  }

  /** A fake JMS message, used only as an identity key for the message-keyed QMID virtual field. */
  private static Message fakeMessage() {
    return (Message)
        Proxy.newProxyInstance(
            IbmMqJakartaJmsListenerQmidTest.class.getClassLoader(),
            new Class<?>[] {Message.class},
            (proxy, method, args) -> {
              throw new UnsupportedOperationException();
            });
  }

  /** A fake IBM MQ consumer/connection whose resolved QMID is a fixed value, read-counted. */
  private static Object fixedQmidConsumer(String qmid, AtomicInteger reads) {
    return Proxy.newProxyInstance(
        IbmMqJakartaJmsListenerQmidTest.class.getClassLoader(),
        new Class<?>[] {JmsReadablePropertyContext.class},
        (proxy, method, args) -> {
          if ("getStringProperty".equals(method.getName())) {
            reads.incrementAndGet();
            return qmid;
          }
          throw new UnsupportedOperationException();
        });
  }

  @Test
  void readQmidReturnsNullForNonIbmObject() {
    // Both the JMS and listener paths funnel through this, and it must never throw for a foreign
    // JMS provider or an unexpected argument.
    assertThat(IbmMqJakartaJmsQmid.readQmid(new Object())).isNull();
    assertThat(IbmMqJakartaJmsQmid.readQmid("not a consumer")).isNull();
  }

  @Test
  void processSpanCarriesIbmMqSystemAndQueueManagerId() {
    CountingListener listener = new CountingListener(new CountDownLatch(1));
    // The association holds the consumer weakly, so the test keeps it reachable.
    Object consumer = fixedQmidConsumer("QMID", new AtomicInteger());
    IbmMqJakartaJmsListenerQmid.associate(consumer, listener);

    assertThat(stampProcessSpan(listener))
        .containsOnly(
            entry("messaging.system.name", "ibm.mq"), entry("ibm.mq.queue_manager.id", "QMID"));
    assertThat(consumer).isNotNull();
  }

  @Test
  void processSpanKeepsIbmMqSystemWhenQueueManagerIdIsUnavailable() {
    // For example while the client reconnects: the provider is still known to be IBM MQ.
    CountingListener listener = new CountingListener(new CountDownLatch(1));
    Object consumer = fixedQmidConsumer(null, new AtomicInteger());
    IbmMqJakartaJmsListenerQmid.associate(consumer, listener);

    assertThat(stampProcessSpan(listener)).containsOnly(entry("messaging.system.name", "ibm.mq"));
    assertThat(consumer).isNotNull();
  }

  @Test
  void processSpanKeepsIbmMqSystemForListenerSharedAcrossQueueManagers() {
    CountingListener listener = new CountingListener(new CountDownLatch(1));
    Object consumerA = fixedQmidConsumer("QMID_A", new AtomicInteger());
    Object consumerB = fixedQmidConsumer("QMID_B", new AtomicInteger());
    IbmMqJakartaJmsListenerQmid.associate(consumerA, listener);
    IbmMqJakartaJmsListenerQmid.associate(consumerB, listener);

    assertThat(stampProcessSpan(listener)).containsOnly(entry("messaging.system.name", "ibm.mq"));
    assertThat(consumerA).isNotSameAs(consumerB);
  }

  @Test
  void processSpanOfOtherJmsProviderIsLeftUntouched() {
    CountingListener listener = new CountingListener(new CountDownLatch(1));
    Object consumer = new Object();
    IbmMqJakartaJmsListenerQmid.associate(consumer, listener);

    assertThat(stampProcessSpan(listener)).isEmpty();
    assertThat(consumer).isNotNull();
  }

  private static Map<String, Object> stampProcessSpan(MessageListener listener) {
    Map<String, Object> attributes = new HashMap<>();
    Span span =
        (Span)
            Proxy.newProxyInstance(
                Span.class.getClassLoader(),
                new Class<?>[] {Span.class},
                (proxy, method, args) -> {
                  if ("isRecording".equals(method.getName())) {
                    return true;
                  }
                  if ("toString".equals(method.getName())) {
                    // the context storage calls toString() when a scope is opened
                    return "recordingSpan";
                  }
                  if ("setAttribute".equals(method.getName())) {
                    attributes.put(((AttributeKey<?>) args[0]).getKey(), args[1]);
                    return proxy;
                  }
                  throw new UnsupportedOperationException();
                });
    try (Scope ignored =
        SpanKey.CONSUMER_PROCESS.storeInContext(Context.current(), span).makeCurrent()) {
      IbmMqJakartaJmsListenerQmid.stamp(listener, null);
    }
    return attributes;
  }

  @Test
  void readQmidRemovesOnlyTrailingPadding() {
    AtomicInteger reads = new AtomicInteger();

    // The identifier is opaque, so only the padding of its fixed width field is removed.
    assertThat(IbmMqJakartaJmsQmid.readQmid(fixedQmidConsumer("QM1_2026-08-10_23.23.00   ", reads)))
        .isEqualTo("QM1_2026-08-10_23.23.00");
    assertThat(IbmMqJakartaJmsQmid.readQmid(fixedQmidConsumer(" QM 1_x ", reads)))
        .isEqualTo(" QM 1_x");
    assertThat(IbmMqJakartaJmsQmid.readQmid(fixedQmidConsumer("   ", reads))).isNull();
  }

  private static class CountingListener implements MessageListener {
    private final CountDownLatch latch;

    CountingListener(CountDownLatch latch) {
      this.latch = latch;
    }

    @Override
    public void onMessage(Message message) {
      latch.countDown();
    }
  }

  /**
   * A minimal {@link JmsReadablePropertyContext} fake: returns {@code null} (simulating an
   * unavailable QMID) on its first read and the real broker's QMID on every read after, so a caller
   * that keeps retrying eventually gets the real value and one that gives up after the first
   * attempt never does.
   */
  private static class FlakyPropertyContext implements JmsReadablePropertyContext {
    private final String qmid;
    private final AtomicInteger reads = new AtomicInteger();

    FlakyPropertyContext(String qmid) {
      this.qmid = qmid;
    }

    int reads() {
      return reads.get();
    }

    @Override
    public String getStringProperty(String name) {
      return reads.getAndIncrement() == 0 ? null : qmid;
    }

    @Override
    public boolean propertyExists(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public char getCharProperty(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean getBooleanProperty(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public byte getByteProperty(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public short getShortProperty(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public int getIntProperty(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public long getLongProperty(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public float getFloatProperty(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public double getDoubleProperty(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Object getObjectProperty(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public byte[] getBytesProperty(String name) {
      throw new UnsupportedOperationException();
    }

    @Override
    public Enumeration<String> getPropertyNames() {
      throw new UnsupportedOperationException();
    }
  }
}
