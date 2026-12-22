/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.sofarpc.v5_4;

import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.alipay.sofa.rpc.common.RpcConstants;
import com.alipay.sofa.rpc.config.ConsumerConfig;
import com.alipay.sofa.rpc.core.request.SofaRequest;
import com.alipay.sofa.rpc.core.response.SofaResponse;
import com.alipay.sofa.rpc.filter.FilterChain;
import com.alipay.sofa.rpc.filter.FilterInvoker;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TracingFilterTest {

  @Mock private Instrumenter<SofaRpcRequest, SofaResponse> instrumenter;

  private ConsumerConfig<?> consumerConfig;
  private SofaRequest request;
  private SofaResponse response;
  private TracingFilter filter;

  @BeforeEach
  void setUp() {
    filter = new TracingFilter(instrumenter, true);
    consumerConfig = new ConsumerConfig<>();
    consumerConfig.setInterfaceId(Runnable.class.getName());
    request = new SofaRequest().setInvokeType(RpcConstants.INVOKER_TYPE_FUTURE);
    response = new SofaResponse();
  }

  @Test
  void completesAsyncRequestOnlyOnce() {
    SofaRpcRequest expectedRequest = SofaRpcRequest.create(request);
    startAsyncRequest();

    filter.onAsyncResponse(consumerConfig, request, response, null);
    filter.onAsyncResponse(consumerConfig, request, response, null);

    verify(instrumenter).start(any(), eq(expectedRequest));
    verify(instrumenter).end(eq(Context.root()), eq(expectedRequest), same(response), isNull());
    assertThat(request.getRequestProps()).isNull();
  }

  @Test
  void concurrentCompletionsEndOnlyOnce() throws Exception {
    startAsyncRequest();

    int completionCount = 16;
    ExecutorService executor = Executors.newFixedThreadPool(completionCount);
    CountDownLatch ready = new CountDownLatch(completionCount);
    CountDownLatch start = new CountDownLatch(1);
    try {
      Future<?>[] futures = new Future<?>[completionCount];
      for (int i = 0; i < completionCount; i++) {
        futures[i] =
            executor.submit(() -> {
              ready.countDown();
              start.await();
              filter.onAsyncResponse(consumerConfig, request, response, null);
              return null;
            });
      }

      ready.await();
      start.countDown();
      for (Future<?> future : futures) {
        future.get();
      }
    } finally {
      executor.shutdownNow();
    }

    verify(instrumenter, times(1)).end(any(), any(), any(), any());
    assertThat(request.getRequestProps()).isNull();
  }

  @Test
  void callbackBeforeInvokeReturnsCompletesRequest() {
    stubInstrumenterStart();
    // The test terminal invoker does not set up SOFA's own client tracer.
    consumerConfig.setFilter(singletonList("-consumerTracer"));
    consumerConfig.setFilterRef(singletonList(filter));
    FilterInvoker invoker = mockInvoker();
    FilterChain chain = FilterChain.buildConsumerChain(consumerConfig, invoker);
    when(invoker.invoke(request))
        .thenAnswer(invocation -> {
          chain.onAsyncResponse(consumerConfig, request, response, null);
          return new SofaResponse();
        });

    chain.invoke(request);

    verify(instrumenter, times(1)).end(any(), any(), same(response), isNull());
    assertThat(request.getRequestProps()).isNull();
  }

  @Test
  void callbackCompletionAndLaterInvokeFailureEndOnlyOnce() {
    IllegalStateException invokeFailure = new IllegalStateException("invoke failed");
    SofaRpcRequest expectedRequest = SofaRpcRequest.create(request);
    stubInstrumenterStart();
    FilterInvoker invoker = mockInvoker();
    when(invoker.invoke(request))
        .thenAnswer(invocation -> {
          filter.onAsyncResponse(consumerConfig, request, response, null);
          throw invokeFailure;
        });

    assertThatThrownBy(() -> filter.invoke(invoker, request)).isSameAs(invokeFailure);

    verify(instrumenter).end(any(), any(), any(), any());
    verify(instrumenter).end(eq(Context.root()), eq(expectedRequest), same(response), isNull());
    assertThat(request.getRequestProps()).isNull();
  }

  @Test
  void invokeFailureAndLaterCallbackEndOnlyOnce() {
    IllegalStateException invokeFailure = new IllegalStateException("invoke failed");
    SofaRpcRequest expectedRequest = SofaRpcRequest.create(request);
    stubInstrumenterStart();
    FilterInvoker invoker = mockInvoker();
    when(invoker.invoke(request)).thenThrow(invokeFailure);

    assertThatThrownBy(() -> filter.invoke(invoker, request)).isSameAs(invokeFailure);
    filter.onAsyncResponse(consumerConfig, request, response, null);

    verify(instrumenter).end(any(), any(), any(), any());
    verify(instrumenter)
        .end(eq(Context.root()), eq(expectedRequest), isNull(), same(invokeFailure));
    assertThat(request.getRequestProps()).isNull();
  }

  @Test
  void asyncStateDoesNotModifyRequestProperties() {
    request.addRequestProp("existing", "value");

    startAsyncRequest();
    filter.onAsyncResponse(consumerConfig, request, response, null);

    assertThat(request.getRequestProps())
        .containsOnlyKeys("existing")
        .containsEntry("existing", "value");
  }

  @Test
  void explicitCallbackErrorWinsOverResponseError() {
    IllegalStateException callbackError = new IllegalStateException("callback failed");
    response.setAppResponse(new IllegalArgumentException("application failed"));
    startAsyncRequest();

    filter.onAsyncResponse(consumerConfig, request, response, callbackError);

    verify(instrumenter).end(any(), any(), any(), same(callbackError));
  }

  @Test
  void extractsApplicationError() {
    IllegalArgumentException applicationError = new IllegalArgumentException("application failed");
    response.setAppResponse(applicationError);
    startAsyncRequest();

    filter.onAsyncResponse(consumerConfig, request, response, null);

    verify(instrumenter).end(any(), any(), any(), same(applicationError));
  }

  @Test
  void completionAfterSynchronousRequestIsNoOp() {
    request.setInvokeType(RpcConstants.INVOKER_TYPE_SYNC);
    stubInstrumenterStart();

    invokeReturningResponse();
    filter.onAsyncResponse(consumerConfig, request, response, null);

    verify(instrumenter, times(1)).end(any(), any(), any(), any());
  }

  @Test
  void localRequestAndCompletionAreNoOp() {
    consumerConfig.setInJVM(true);

    invokeReturningResponse();
    filter.onAsyncResponse(consumerConfig, request, response, null);

    verifyNoInteractions(instrumenter);
  }

  @Test
  void completionWithoutAsyncStateIsNoOp() {
    filter.onAsyncResponse(consumerConfig, request, response, null);

    verifyNoInteractions(instrumenter);
  }

  private void startAsyncRequest() {
    stubInstrumenterStart();
    invokeReturningResponse();
  }

  private void stubInstrumenterStart() {
    when(instrumenter.shouldStart(any(), any())).thenReturn(true);
    when(instrumenter.start(any(), any())).thenReturn(Context.root());
  }

  private void invokeReturningResponse() {
    FilterInvoker invoker = mockInvoker();
    when(invoker.invoke(request)).thenReturn(response);
    filter.invoke(invoker, request);
  }

  private FilterInvoker mockInvoker() {
    FilterInvoker invoker = mock(FilterInvoker.class);
    when(invoker.getConfig()).thenReturn(consumerConfig);
    return invoker;
  }
}
