/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0;

import static io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.endRpc;
import static io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.getRequestAndContext;
import static io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.startRpc;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.RpcScope;
import java.io.IOException;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class HbaseClientStateTest {

  @ParameterizedTest
  @CsvSource({"false, false", "false, true", "true, false", "true, true"})
  void nestedRpcRestoresEnclosingState(
      boolean suppressed,
      boolean exceptionalExit,
      @Mock Instrumenter<HbaseRequest, Void> instrumenter) {
    HbaseRequest outerRequest = HbaseRequest.create("Get", null, null, null);
    HbaseRequest nestedRequest = HbaseRequest.create("Put", null, null, null);
    Context caller = Context.current();
    ContextKey<String> key = ContextKey.named("rpc");
    Context outerContext = caller.with(key, "outer");
    Context nestedContext = outerContext.with(key, "nested");
    when(instrumenter.shouldStart(caller, outerRequest)).thenReturn(true);
    when(instrumenter.start(caller, outerRequest)).thenReturn(outerContext);
    when(instrumenter.shouldStart(outerContext, nestedRequest)).thenReturn(!suppressed);
    if (!suppressed) {
      when(instrumenter.start(outerContext, nestedRequest)).thenReturn(nestedContext);
    }

    RpcScope outer = startRpc(instrumenter, outerRequest);
    IOException failure = exceptionalExit ? new IOException("nested RPC") : null;
    try {
      RequestAndContext outerState = getRequestAndContext();
      assertThat(outerState).isNotNull();
      RpcScope nested = startRpc(instrumenter, nestedRequest);
      try {
        if (suppressed) {
          assertThat(getRequestAndContext()).isNull();
          assertThat(Context.current()).isSameAs(outerContext);
        } else {
          assertThat(getRequestAndContext())
              .extracting(RequestAndContext::getRequest)
              .isSameAs(nestedRequest);
          assertThat(Context.current()).isSameAs(nestedContext);
        }
      } finally {
        endRpc(instrumenter, nested, failure);
      }
      assertThat(getRequestAndContext()).isSameAs(outerState);
      assertThat(Context.current()).isSameAs(outerContext);
    } finally {
      endRpc(instrumenter, outer, null);
    }
    assertThat(getRequestAndContext()).isNull();
    assertThat(Context.current()).isSameAs(caller);

    if (!suppressed && failure != null) {
      verify(instrumenter).end(nestedContext, nestedRequest, null, failure);
    } else {
      verify(instrumenter, never()).end(any(), eq(nestedRequest), isNull(), any());
    }
    verify(instrumenter, never()).end(any(), eq(outerRequest), isNull(), any());
  }
}
