/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.nats.v2_17;

import io.nats.client.Connection;
import io.nats.client.Message;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.nats.v2_17.internal.NatsRequest;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;

class SpanFinisher implements BiConsumer<Message, Throwable> {
  private final Instrumenter<NatsRequest, NatsRequest> instrumenter;
  private final Context context;
  private final Connection connection;
  private final NatsRequest request;

  SpanFinisher(
      Instrumenter<NatsRequest, NatsRequest> instrumenter,
      Context context,
      Connection connection,
      NatsRequest request) {
    this.instrumenter = instrumenter;
    this.context = context;
    this.connection = connection;
    this.request = request;
  }

  @Override
  public void accept(@Nullable Message message, @Nullable Throwable replyError) {
    NatsRequest response = message == null ? null : NatsRequest.create(connection, message);
    // The future tracks the reply, not whether JNATS queued the publish.
    // JNATS reports discarded messages separately via ErrorListener.messageDiscarded.
    Throwable operationError = request.isJetStreamSettlement() ? replyError : null;
    instrumenter.end(context, request, response, operationError);
  }
}
