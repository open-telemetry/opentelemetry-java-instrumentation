/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.hbase.client.v2_0;

import static io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.getRequestAndContext;
import static io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.resetRequestAndContext;
import static io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.setRequestAndContext;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseRequest;
import io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.RequestAndContext;
import io.opentelemetry.javaagent.instrumentation.hbase.client.v2_0.AbstractRpcClientInstrumentation.CallMethodAdvice;
import io.opentelemetry.javaagent.instrumentation.hbase.client.v2_0.AbstractRpcClientInstrumentation.CallMethodAdvice.AdviceScope;
import java.io.IOException;
import org.apache.hadoop.hbase.ipc.AbstractRpcClient;
import org.apache.hadoop.hbase.shaded.protobuf.generated.ClientProtos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AbstractRpcClientInstrumentationTest {
  @AfterEach
  void cleanup() {
    resetRequestAndContext();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void suppressedNestedCallHidesOuterRequest(boolean exceptionalExit) {
    AbstractRpcClient<?> client = mock(AbstractRpcClient.class);
    AdviceScope outer = enter(client);
    try {
      assertThat(outer).isNotNull();
      RequestAndContext outerRequest = getRequestAndContext();
      assertThat(outerRequest).isNotNull();
      AdviceScope nested = enter(client);
      try {
        assertThat(getRequestAndContext()).isNull();
      } finally {
        CallMethodAdvice.onExit(exceptionalExit ? new IOException("nested") : null, nested);
      }
      assertThat(getRequestAndContext()).isSameAs(outerRequest);
      assertThat(Context.current()).isSameAs(outerRequest.getContext());
    } finally {
      CallMethodAdvice.onExit(null, outer);
    }
    assertThat(getRequestAndContext()).isNull();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void installedEntryRestoresPreviousRequest(boolean exceptionalExit) {
    Context caller = Context.current();
    RequestAndContext previous =
        RequestAndContext.create(HbaseRequest.create("Get", null, null, null), () -> {}, caller);
    setRequestAndContext(previous);
    AdviceScope invocation = enter(mock(AbstractRpcClient.class));
    try {
      assertThat(invocation).isNotNull();
      assertThat(getRequestAndContext()).isNotNull().isNotSameAs(previous);
    } finally {
      CallMethodAdvice.onExit(exceptionalExit ? new IOException("call") : null, invocation);
    }
    assertThat(getRequestAndContext()).isSameAs(previous);
    assertThat(Context.current()).isSameAs(caller);
  }

  private static AdviceScope enter(AbstractRpcClient<?> client) {
    return CallMethodAdvice.onEnter(
        client,
        ClientProtos.ClientService.getDescriptor().findMethodByName("Get"),
        ClientProtos.GetRequest.getDefaultInstance());
  }
}
