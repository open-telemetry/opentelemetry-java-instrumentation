/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.thrift.v0_13.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.thrift.v0_13.ThriftRequest;
import io.opentelemetry.instrumentation.thrift.v0_13.ThriftResponse;
import org.apache.thrift.protocol.TMessage;
import org.apache.thrift.protocol.TMessageType;
import org.apache.thrift.protocol.TProtocol;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ServerProtocolStateTest {

  @Mock private TProtocol protocol;
  @Mock private Instrumenter<ThriftRequest, ThriftResponse> instrumenter;

  @Test
  void inputStateSurvivesDecoratorReplacementAndCompletesOnce() throws Exception {
    when(protocol.readMessageBegin()).thenReturn(new TMessage("method", TMessageType.ONEWAY, 1));
    when(instrumenter.shouldStart(any(), any())).thenReturn(true);
    Context parent = Context.current();
    ContextKey<String> key = ContextKey.named("test-state");
    Context context = parent.with(key, "active");
    when(instrumenter.start(any(), any())).thenReturn(context);
    ServerInProtocolDecorator.State state = new ServerInProtocolDecorator.State();
    new ServerInProtocolDecorator(protocol, instrumenter, state).setServiceName("service");
    new ServerInProtocolDecorator(protocol, instrumenter, state).readMessageBegin();
    ServerInProtocolDecorator completion =
        new ServerInProtocolDecorator(protocol, instrumenter, state);

    try {
      new ServerInProtocolDecorator(protocol, instrumenter, state).readMessageEnd();
      assertThat(Context.current().get(key)).isEqualTo("active");
      assertThat(completion.isOneway()).isTrue();
    } finally {
      completion.closeScope();
    }
    assertThat(Context.current()).isSameAs(parent);
    completion.endSpan(null, false);
    new ServerInProtocolDecorator(protocol, instrumenter, state).endSpan(null, false);

    ArgumentCaptor<ThriftRequest> request = ArgumentCaptor.forClass(ThriftRequest.class);
    verify(instrumenter).end(same(context), request.capture(), isNull(), isNull());
    assertThat(request.getValue().getServiceName()).isEqualTo("service");
    assertThat(request.getValue().getMethodName()).isEqualTo("method");
  }

  @Test
  void outputStateSurvivesDecoratorReplacementAndResetsForNextCall() throws Exception {
    ServerOutProtocolDecorator.State state = new ServerOutProtocolDecorator.State();
    ServerOutProtocolDecorator first = new ServerOutProtocolDecorator(protocol, state);
    ServerOutProtocolDecorator second = new ServerOutProtocolDecorator(protocol, state);

    first.writeMessageBegin(new TMessage("method", TMessageType.EXCEPTION, 1));
    assertThat(second.hasException()).isTrue();
    second.resetExceptionState();
    assertThat(first.hasException()).isFalse();
  }
}
