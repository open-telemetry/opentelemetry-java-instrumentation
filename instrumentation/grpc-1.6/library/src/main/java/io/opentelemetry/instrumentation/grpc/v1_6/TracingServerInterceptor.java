/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import io.grpc.Contexts;
import io.grpc.ForwardingServerCall;
import io.grpc.ForwardingServerCallListener;
import io.grpc.Grpc;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLongFieldUpdater;
import javax.annotation.Nullable;

final class TracingServerInterceptor implements ServerInterceptor {

  private static final AttributeKey<Boolean> GRPC_CANCELED =
      AttributeKey.booleanKey("grpc.canceled");
  private static final AttributeKey<Long> GRPC_RECEIVED_MESSAGE_COUNT =
      AttributeKey.longKey("grpc.received.message_count");
  private static final AttributeKey<Long> GRPC_SENT_MESSAGE_COUNT =
      AttributeKey.longKey("grpc.sent.message_count");
  // copied from MessageIncubatingAttributes
  private static final AttributeKey<Long> MESSAGE_ID = AttributeKey.longKey("message.id");
  private static final AttributeKey<String> MESSAGE_TYPE = AttributeKey.stringKey("message.type");
  // copied from MessageIncubatingAttributes.MessageTypeValues
  private static final String SENT = "SENT";
  private static final String RECEIVED = "RECEIVED";

  @SuppressWarnings("rawtypes") // AtomicLongFieldUpdater.newUpdater loses generic type
  private static final AtomicLongFieldUpdater<TracingServerCall> SENT_MESSAGE_ID_UPDATER =
      AtomicLongFieldUpdater.newUpdater(TracingServerCall.class, "sentMessageId");

  @SuppressWarnings("rawtypes") // AtomicLongFieldUpdater.newUpdater loses generic type
  private static final AtomicLongFieldUpdater<TracingServerCall> RECEIVED_MESSAGE_ID_UPDATER =
      AtomicLongFieldUpdater.newUpdater(TracingServerCall.class, "receivedMessageId");

  private final Instrumenter<GrpcRequest, Status> instrumenter;
  private final boolean captureExperimentalSpanAttributes;
  private final boolean emitMessageEvents;

  TracingServerInterceptor(
      Instrumenter<GrpcRequest, Status> instrumenter,
      boolean captureExperimentalSpanAttributes,
      boolean emitMessageEvents) {
    this.instrumenter = instrumenter;
    this.captureExperimentalSpanAttributes = captureExperimentalSpanAttributes;
    this.emitMessageEvents = emitMessageEvents;
  }

  @Override
  public <REQUEST, RESPONSE> ServerCall.Listener<REQUEST> interceptCall(
      ServerCall<REQUEST, RESPONSE> call,
      Metadata headers,
      ServerCallHandler<REQUEST, RESPONSE> next) {
    String authority = call.getAuthority();
    if (authority == null) {
      // Armeria grpc server call does not implement getAuthority(). In
      // ArmeriaServerCallInstrumentation we store the value for the authority header in a virtual
      // field.
      authority = GrpcAuthorityStorage.getAuthority(call);
    }

    io.grpc.Attributes attributes = call.getAttributes();
    GrpcRequest request =
        GrpcRequest.createServerRequest(
            call.getMethodDescriptor(),
            headers,
            attributes.get(Grpc.TRANSPORT_ATTR_REMOTE_ADDR),
            GrpcAttributesUtil.getLocalSocketAddress(attributes),
            authority);
    Context parentContext = Context.current();
    if (!instrumenter.shouldStart(parentContext, request)) {
      return next.startCall(call, headers);
    }

    Context context = instrumenter.start(parentContext, request);
    TracingServerCall<REQUEST, RESPONSE> tracingCall =
        new TracingServerCall<>(call, context, request);

    try (Scope ignored = context.makeCurrent()) {
      return tracingCall.start(headers, next);
    } catch (Throwable t) {
      tracingCall.end(Status.UNKNOWN, t, /* recordExperimentalAttributes= */ false);
      throw t;
    }
  }

  final class TracingServerCall<REQUEST, RESPONSE>
      extends ForwardingServerCall.SimpleForwardingServerCall<REQUEST, RESPONSE> {
    private final Context context;
    private final GrpcRequest request;
    private final AtomicBoolean ended = new AtomicBoolean();
    private Status status;

    // Used by SENT_MESSAGE_ID_UPDATER
    @SuppressWarnings("UnusedVariable")
    volatile long sentMessageId;

    // Used by RECEIVED_MESSAGE_ID_UPDATER
    @SuppressWarnings("UnusedVariable")
    volatile long receivedMessageId;

    TracingServerCall(
        ServerCall<REQUEST, RESPONSE> delegate, Context context, GrpcRequest request) {
      super(delegate);
      this.context = context;
      this.request = request;
    }

    TracingServerCallListener start(Metadata headers, ServerCallHandler<REQUEST, RESPONSE> next) {
      return new TracingServerCallListener(
          Contexts.interceptCall(io.grpc.Context.current(), this, headers, next));
    }

    @Override
    public void sendMessage(RESPONSE message) {
      request.setResponseSize(BodySizeUtil.getBodySize(message));
      try (Scope ignored = context.makeCurrent()) {
        super.sendMessage(message);
      }
      long messageId = SENT_MESSAGE_ID_UPDATER.incrementAndGet(this);
      if (emitMessageEvents) {
        Attributes attributes = Attributes.of(MESSAGE_TYPE, SENT, MESSAGE_ID, messageId);
        Span.fromContext(context).addEvent("message", attributes);
      }
    }

    @Override
    public void close(Status status, Metadata trailers) {
      this.status = status;
      try {
        delegate().close(status, trailers);
      } catch (Throwable t) {
        end(status, t, /* recordExperimentalAttributes= */ false);
        throw t;
      }
    }

    private void end(
        Status response, @Nullable Throwable error, boolean recordExperimentalAttributes) {
      // Application close failures can overlap the listener's terminal notification.
      if (!ended.compareAndSet(false, true)) {
        return;
      }
      if (recordExperimentalAttributes) {
        Span span = Span.fromContext(context);
        span.setAttribute(GRPC_RECEIVED_MESSAGE_COUNT, RECEIVED_MESSAGE_ID_UPDATER.get(this));
        span.setAttribute(GRPC_SENT_MESSAGE_COUNT, SENT_MESSAGE_ID_UPDATER.get(this));
        if (Status.CANCELLED.equals(status)) {
          span.setAttribute(GRPC_CANCELED, true);
        }
      }
      instrumenter.end(context, request, response, error);
    }

    final class TracingServerCallListener
        extends ForwardingServerCallListener.SimpleForwardingServerCallListener<REQUEST> {

      TracingServerCallListener(Listener<REQUEST> delegate) {
        super(delegate);
      }

      @Override
      public void onMessage(REQUEST message) {
        request.setRequestSize(BodySizeUtil.getBodySize(message));
        long messageId = RECEIVED_MESSAGE_ID_UPDATER.incrementAndGet(TracingServerCall.this);
        if (emitMessageEvents) {
          Attributes attributes = Attributes.of(MESSAGE_TYPE, RECEIVED, MESSAGE_ID, messageId);
          Span.fromContext(context).addEvent("message", attributes);
        }
        delegate().onMessage(message);
      }

      @Override
      public void onHalfClose() {
        try {
          delegate().onHalfClose();
        } catch (Throwable t) {
          end(Status.UNKNOWN, t, /* recordExperimentalAttributes= */ false);
          throw t;
        }
      }

      @Override
      public void onCancel() {
        try {
          delegate().onCancel();
        } catch (Throwable t) {
          end(Status.UNKNOWN, t, captureExperimentalSpanAttributes);
          throw t;
        }
        end(Status.CANCELLED, null, captureExperimentalSpanAttributes);
      }

      @Override
      public void onComplete() {
        try {
          delegate().onComplete();
        } catch (Throwable t) {
          end(Status.UNKNOWN, t, captureExperimentalSpanAttributes);
          throw t;
        }
        if (status == null) {
          status = Status.UNKNOWN;
        }
        end(
            status,
            GrpcSpanStatusExtractor.isServerError(status) ? status.getCause() : null,
            captureExperimentalSpanAttributes);
      }

      @Override
      public void onReady() {
        try {
          delegate().onReady();
        } catch (Throwable t) {
          end(Status.UNKNOWN, t, captureExperimentalSpanAttributes);
          throw t;
        }
      }
    }
  }
}
