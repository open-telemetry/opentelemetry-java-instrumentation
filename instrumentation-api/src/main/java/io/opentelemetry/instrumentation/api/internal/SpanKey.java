/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import javax.annotation.Nullable;

/**
 * Makes span keys for specific instrumentation accessible to enrich and suppress spans.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class SpanKey {

  /* Context keys */

  // span kind keys
  private static final ContextKey<Span> KIND_SERVER_KEY =
      ContextKey.named("opentelemetry-traces-span-key-kind-server");
  private static final ContextKey<Span> KIND_CLIENT_KEY =
      ContextKey.named("opentelemetry-traces-span-key-kind-client");
  private static final ContextKey<Span> KIND_CONSUMER_KEY =
      ContextKey.named("opentelemetry-traces-span-key-kind-consumer");
  private static final ContextKey<Span> KIND_PRODUCER_KEY =
      ContextKey.named("opentelemetry-traces-span-key-kind-producer");

  // semantic convention keys
  private static final ContextKey<Span> HTTP_SERVER_KEY =
      ContextKey.named("opentelemetry-traces-span-key-http-server");
  private static final ContextKey<Span> RPC_SERVER_KEY =
      ContextKey.named("opentelemetry-traces-span-key-rpc-server");

  private static final ContextKey<Span> HTTP_CLIENT_KEY =
      ContextKey.named("opentelemetry-traces-span-key-http-client");
  private static final ContextKey<Span> RPC_CLIENT_KEY =
      ContextKey.named("opentelemetry-traces-span-key-rpc-client");
  private static final ContextKey<Span> DB_CLIENT_KEY =
      ContextKey.named("opentelemetry-traces-span-key-db-client");
  private static final ContextKey<Span> GEN_AI_CLIENT_KEY =
      ContextKey.named("opentelemetry-traces-span-key-gen-ai-client");

  private static final ContextKey<Span> PRODUCER_CREATE_KEY =
      ContextKey.named("opentelemetry-traces-span-key-producer-create");
  private static final ContextKey<Span> PRODUCER_KEY =
      ContextKey.named("opentelemetry-traces-span-key-producer");
  private static final ContextKey<Span> CONSUMER_RECEIVE_KEY =
      ContextKey.named("opentelemetry-traces-span-key-consumer-receive");
  private static final ContextKey<Span> CONSUMER_PROCESS_KEY =
      ContextKey.named("opentelemetry-traces-span-key-consumer-process");
  private static final ContextKey<Span> CONSUMER_SETTLE_KEY =
      ContextKey.named("opentelemetry-traces-span-key-consumer-settle");

  /* Span keys */

  // span kind keys
  public static final SpanKey KIND_SERVER = new SpanKey(KIND_SERVER_KEY);
  public static final SpanKey KIND_CLIENT = new SpanKey(KIND_CLIENT_KEY);
  public static final SpanKey KIND_CONSUMER = new SpanKey(KIND_CONSUMER_KEY);
  public static final SpanKey KIND_PRODUCER = new SpanKey(KIND_PRODUCER_KEY);

  // semantic convention keys
  public static final SpanKey HTTP_SERVER = new SpanKey(HTTP_SERVER_KEY);
  public static final SpanKey RPC_SERVER = new SpanKey(RPC_SERVER_KEY);

  public static final SpanKey HTTP_CLIENT = new SpanKey(HTTP_CLIENT_KEY);
  public static final SpanKey RPC_CLIENT = new SpanKey(RPC_CLIENT_KEY);
  public static final SpanKey DB_CLIENT = new SpanKey(DB_CLIENT_KEY);
  public static final SpanKey GEN_AI_CLIENT = new SpanKey(GEN_AI_CLIENT_KEY);

  public static final SpanKey PRODUCER_CREATE = new SpanKey(PRODUCER_CREATE_KEY);
  public static final SpanKey PRODUCER = new SpanKey(PRODUCER_KEY);
  public static final SpanKey CONSUMER_RECEIVE = new SpanKey(CONSUMER_RECEIVE_KEY);
  public static final SpanKey CONSUMER_PROCESS = new SpanKey(CONSUMER_PROCESS_KEY);
  public static final SpanKey CONSUMER_SETTLE = new SpanKey(CONSUMER_SETTLE_KEY);

  private final ContextKey<Span> key;

  private SpanKey(ContextKey<Span> key) {
    this.key = key;
  }

  public Context storeInContext(Context context, Span span) {
    return context.with(key, span);
  }

  /** Returns a view that hides this marker for a suppression check. */
  public Context maskInContext(Context context) {
    return new Context() {
      @Override
      @Nullable
      public <V> V get(ContextKey<V> contextKey) {
        return contextKey == key ? null : context.get(contextKey);
      }

      @Override
      public <V> Context with(ContextKey<V> contextKey, V value) {
        Context updated = context.with(contextKey, value);
        return contextKey == key ? updated : maskInContext(updated);
      }
    };
  }

  @Nullable
  public Span fromContextOrNull(Context context) {
    return context.get(key);
  }

  @Override
  public String toString() {
    return key.toString();
  }
}
