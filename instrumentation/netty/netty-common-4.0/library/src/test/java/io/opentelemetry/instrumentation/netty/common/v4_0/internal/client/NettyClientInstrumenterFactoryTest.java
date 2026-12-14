/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.netty.common.v4_0.internal.client;

import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeSchemaUrl;
import static org.mockito.Mockito.mock;

import io.netty.channel.Channel;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.semconv.SchemaUrls;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class NettyClientInstrumenterFactoryTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Test
  void errorOnlySslUsesHttpSchema() {
    NettyClientInstrumenterFactory factory =
        new NettyClientInstrumenterFactory(
            NettyClientInstrumenterBuilderFactory.create("test", testing.getOpenTelemetry()),
            NettyConnectionInstrumentationFlag.DISABLED,
            NettyConnectionInstrumentationFlag.ERROR_ONLY);
    NettySslInstrumenter instrumenter = factory.createSslInstrumenter();
    NettySslRequest request = NettySslRequest.create(mock(Channel.class));

    Context context = instrumenter.start(Context.root(), request);
    instrumenter.end(context, request, new SSLHandshakeException("handshake failed"));

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("SSL handshake")
                .hasKind(SpanKind.CLIENT)
                .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_41_0))));
  }
}
