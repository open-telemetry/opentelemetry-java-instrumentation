/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.common.v4_0.internal.client;

import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeSchemaUrl;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.netty.channel.Channel;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.netty.common.internal.NettyConnectionRequest;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.semconv.SchemaUrls;
import java.net.InetSocketAddress;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class NettyClientInstrumenterFactoryTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @ParameterizedTest
  @EnumSource(
      value = NettyConnectionInstrumentationFlag.class,
      names = {"ENABLED", "ERROR_ONLY"})
  void connectionSchema(NettyConnectionInstrumentationFlag mode) {
    NettyClientInstrumenterFactory factory =
        new NettyClientInstrumenterFactory(
            NettyClientInstrumenterBuilderFactory.create("test", testing.getOpenTelemetry()),
            mode,
            NettyConnectionInstrumentationFlag.DISABLED);
    NettyConnectionInstrumenter instrumenter =
        factory.createConnectionInstrumenter(testing.getOpenTelemetry());
    NettyConnectionRequest request =
        NettyConnectionRequest.connect(InetSocketAddress.createUnresolved("localhost", 8080));
    IllegalStateException error = new IllegalStateException("connection failed");

    assertThat(instrumenter.shouldStart(Context.root(), request)).isTrue();
    Context context = instrumenter.start(Context.root(), request);
    instrumenter.end(context, request, null, error);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("CONNECT")
                .hasNoParent()
                .hasKind(
                    mode == NettyConnectionInstrumentationFlag.ENABLED
                        ? SpanKind.INTERNAL
                        : SpanKind.CLIENT)
                .hasException(error)
                .satisfies(
                    hasScopeSchemaUrl(
                        mode == NettyConnectionInstrumentationFlag.ENABLED
                            ? null
                            : SchemaUrls.V1_41_0))));
  }

  @ParameterizedTest
  @EnumSource(
      value = NettyConnectionInstrumentationFlag.class,
      names = {"ENABLED", "ERROR_ONLY"})
  void sslSchema(NettyConnectionInstrumentationFlag mode) {
    NettyClientInstrumenterFactory factory =
        new NettyClientInstrumenterFactory(
            NettyClientInstrumenterBuilderFactory.create("test", testing.getOpenTelemetry()),
            NettyConnectionInstrumentationFlag.DISABLED,
            mode);
    NettySslInstrumenter instrumenter = factory.createSslInstrumenter();
    Channel channel = mock(Channel.class);
    when(channel.remoteAddress()).thenReturn(InetSocketAddress.createUnresolved("localhost", 8080));
    NettySslRequest request = NettySslRequest.create(channel);
    SSLHandshakeException error = new SSLHandshakeException("handshake failed");

    assertThat(instrumenter.shouldStart(Context.root(), request)).isTrue();
    Context context = instrumenter.start(Context.root(), request);
    instrumenter.end(context, request, error);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("SSL handshake")
                .hasNoParent()
                .hasKind(
                    mode == NettyConnectionInstrumentationFlag.ENABLED
                        ? SpanKind.INTERNAL
                        : SpanKind.CLIENT)
                .hasException(error)
                .satisfies(
                    hasScopeSchemaUrl(
                        mode == NettyConnectionInstrumentationFlag.ENABLED
                            ? null
                            : SchemaUrls.V1_41_0))));
  }
}
