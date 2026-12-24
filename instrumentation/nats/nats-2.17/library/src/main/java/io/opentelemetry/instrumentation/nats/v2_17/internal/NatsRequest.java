/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.nats.v2_17.internal;

import com.google.auto.value.AutoValue;
import io.nats.client.Connection;
import io.nats.client.JetStreamSubscription;
import io.nats.client.Message;
import io.nats.client.Subscription;
import io.nats.client.impl.Headers;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
@AutoValue
public abstract class NatsRequest {

  public static NatsRequest createForProcessing(Message message) {
    return create(message.getConnection(), message, getWildcardSubscriptionSubject(message));
  }

  public static NatsRequest create(
      Connection connection,
      String subject,
      @Nullable String replyTo,
      @Nullable Headers headers,
      @Nullable byte[] body) {
    return new AutoValue_NatsRequest(
        replyTo,
        connection.getServerInfo().getClientId(),
        subject,
        null,
        NatsSubject.getJetStreamSettlementOperationName(subject, body),
        headers,
        connection.getOptions().getInboxPrefix());
  }

  public static NatsRequest create(Connection connection, Message message) {
    return create(connection, message, null);
  }

  private static NatsRequest create(
      Connection connection, Message message, @Nullable String destinationTemplate) {
    String subject = message.getSubject();
    return new AutoValue_NatsRequest(
        message.getReplyTo(),
        connection.getServerInfo().getClientId(),
        subject,
        destinationTemplate,
        NatsSubject.getJetStreamSettlementOperationName(subject, message.getData()),
        message.getHeaders(),
        connection.getOptions().getInboxPrefix());
  }

  @Nullable
  private static String getWildcardSubscriptionSubject(Message message) {
    Subscription subscription = message.getSubscription();
    // JetStream subscriptions expose the delivery subject, not the stream's filter subject.
    if (subscription == null
        || subscription instanceof JetStreamSubscription
        || message.isJetStream()) {
      return null;
    }
    String subject = subscription.getSubject();
    return NatsSubject.hasWildcard(subject) ? subject : null;
  }

  @Nullable
  public abstract String getReplyTo();

  public abstract int getClientId();

  public abstract String getSubject();

  @Nullable
  abstract String getDestinationTemplate();

  /** Returns whether this request targets a JetStream message settlement subject. */
  public final boolean isJetStreamSettlement() {
    return NatsSubject.isJetStreamSettlement(getSubject());
  }

  @Nullable
  public abstract String getJetStreamSettlementOperationName();

  @Nullable
  public abstract Headers getHeaders();

  public abstract String getInboxPrefix();
}
