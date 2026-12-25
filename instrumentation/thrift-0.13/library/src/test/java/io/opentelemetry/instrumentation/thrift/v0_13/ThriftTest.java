/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.thrift.v0_13;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.Collections.emptyMap;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import custom.CustomService;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import org.apache.thrift.TException;
import org.apache.thrift.TProcessor;
import org.apache.thrift.protocol.TBinaryProtocol;
import org.apache.thrift.protocol.TProtocol;
import org.apache.thrift.protocol.TProtocolFactory;
import org.apache.thrift.transport.TMemoryBuffer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ThriftTest extends AbstractThriftTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  static ThriftTelemetry telemetry;

  @BeforeAll
  static void setup() {
    telemetry = ThriftTelemetry.create(testing.getOpenTelemetry());
  }

  @Override
  protected InstrumentationExtension getTesting() {
    return testing;
  }

  @Override
  protected TProcessor configure(TProcessor processor, String serviceName) {
    return telemetry.instrument(processor, serviceName);
  }

  @Override
  protected TProtocol configure(TProtocol protocol) {
    return telemetry.instrument(protocol);
  }

  @Override
  protected TProtocolFactory configure(TProtocolFactory protocolFactory) {
    return telemetry.instrumentClientProtocolFactory(protocolFactory);
  }

  @Override
  protected CustomService.AsyncIface configure(CustomService.AsyncClient asyncClient) {
    return telemetry.instrument(asyncClient, CustomService.AsyncIface.class);
  }

  @Override
  protected CustomService.Iface configure(CustomService.Client client) {
    return telemetry.instrument(client, CustomService.Iface.class);
  }

  @Override
  protected TProtocolFactory configureServerInProtocolFactory(TProtocolFactory protocolFactory) {
    return telemetry.instrumentServerInProtocolFactory(protocolFactory);
  }

  @Override
  protected TProtocolFactory configureServerOutProtocolFactory(TProtocolFactory protocolFactory) {
    return telemetry.instrumentServerOutProtocolFactory(protocolFactory);
  }

  @Override
  protected boolean hasAsyncServerNetworkAttributes() {
    return false;
  }

  @ParameterizedTest
  @ValueSource(strings = {"simple", "threadPool"})
  void instrumentedClientPlainSimpleServer(String serverKind) throws Exception {
    int port = startServer(serverKind, false);
    CustomService.Iface client = createClient(port, true);

    assertThat(client.say("Plain", "Server")).isEqualTo("Say Plain Server");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> assertClientSpan(span, "say", port).hasNoParent()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"simple", "threadPool"})
  void plainClientInstrumentedSimpleServer(String serverKind) throws Exception {
    int port = startServer(serverKind, true);
    CustomService.Iface client = createClient(port, false);

    assertThat(client.say("Instrumented", "Server")).isEqualTo("Say Instrumented Server");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span -> assertServerSpan(span, "say", port).hasNoParent()));
  }

  @Test
  void customPropagatorCanSupplyParentWithoutHeaders() throws TException {
    SpanContext remoteParent =
        SpanContext.createFromRemoteParent(
            "0123456789abcdef0123456789abcdef",
            "0123456789abcdef",
            TraceFlags.getSampled(),
            TraceState.getDefault());
    TextMapPropagator propagator = mock(TextMapPropagator.class);
    when(propagator.extract(any(), eq(emptyMap()), any()))
        .thenAnswer(invocation -> invocation.<Context>getArgument(0).with(Span.wrap(remoteParent)));
    OpenTelemetry openTelemetry =
        mock(OpenTelemetry.class, delegatesTo(testing.getOpenTelemetry()));
    when(openTelemetry.getPropagators()).thenReturn(ContextPropagators.create(propagator));
    TProcessor server =
        ThriftTelemetry.create(openTelemetry)
            .instrument(new CustomService.Processor<>(new CustomHandler()), "test");

    TBinaryProtocol request = new TBinaryProtocol(new TMemoryBuffer(128));
    TBinaryProtocol response = new TBinaryProtocol(new TMemoryBuffer(128));
    CustomService.Client client = new CustomService.Client(response, request);
    client.send_say("Plain", "Client");
    server.process(request, response);

    assertThat(client.recv_say()).isEqualTo("Say Plain Client");
    assertThat(testing.spans())
        .satisfiesExactly(span ->
            assertThat(span)
                .hasName("test/say")
                .hasKind(SpanKind.SERVER)
                .hasTraceId(remoteParent.getTraceId())
                .hasParentSpanId(remoteParent.getSpanId()));
    verify(propagator).extract(any(), any(), any());
  }
}
