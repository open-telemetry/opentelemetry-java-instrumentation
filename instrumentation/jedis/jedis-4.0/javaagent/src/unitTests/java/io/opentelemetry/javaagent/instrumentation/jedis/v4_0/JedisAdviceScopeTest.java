/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v4_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.Collections.emptyList;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.instrumentation.jedis.v4_0.JedisConnectionInstrumentation.AdviceScope;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import java.net.Socket;
import java.net.SocketAddress;
import org.junit.jupiter.api.Test;
import redis.clients.jedis.Protocol;

class JedisAdviceScopeTest {

  @Test
  void closesScopeAndEndsSpanWhenPeerCaptureFails() {
    InMemorySpanExporter spanExporter = InMemorySpanExporter.create();
    SdkTracerProvider tracerProvider =
        SdkTracerProvider.builder()
            .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
            .build();
    try (OpenTelemetrySdk openTelemetry =
        OpenTelemetrySdk.builder().setTracerProvider(tracerProvider).build()) {
      GlobalOpenTelemetry.resetForTest();
      GlobalOpenTelemetry.set(openTelemetry);

      Context parent = Context.current();
      JedisRequest request = JedisRequest.create(Protocol.Command.PING, emptyList());
      AdviceScope adviceScope = requireNonNull(AdviceScope.start(request));

      IllegalStateException failure = new IllegalStateException("peer address unavailable");
      Socket socket =
          new Socket() {
            @Override
            public SocketAddress getRemoteSocketAddress() {
              assertThat(Context.current()).isSameAs(parent);
              throw failure;
            }
          };
      assertThatThrownBy(() -> adviceScope.end(socket, null)).isSameAs(failure);
      assertThat(Context.current()).isSameAs(parent);
      assertThat(spanExporter.getFinishedSpanItems())
          .singleElement()
          .satisfies(span -> assertThat(span).hasName("PING").hasStatus(StatusData.unset()));
    } finally {
      GlobalOpenTelemetry.resetForTest();
    }
  }
}
