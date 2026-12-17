/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusBuilder;
import java.lang.reflect.Method;
import java.util.concurrent.ExecutionException;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.remoting.TimeoutException;
import org.apache.dubbo.rpc.AppResponse;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.RpcException;
import org.apache.dubbo.rpc.RpcInvocation;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockMakers;

class DubboRpcStatusTest {

  @Test
  void synchronousClientTimeout() {
    DubboRequest request = nativeRequest();
    DubboRpcAttributesGetter client = new DubboRpcAttributesGetter(true);
    TimeoutException timeout = new TimeoutException(false, null, null, "timeout");
    RpcException error =
        new RpcException(RpcException.TIMEOUT_EXCEPTION, new ExecutionException(timeout));

    assertThat(client.getRpcStatusCode(request, null, error)).isEqualTo("CLIENT_TIMEOUT");
    assertThat(client.getErrorType(request, null, error)).isEqualTo("CLIENT_TIMEOUT");

    AppResponse response = new AppResponse(error);
    assertThat(client.getRpcStatusCode(request, response, error)).isNull();
    assertThat(client.getErrorType(request, response, error))
        .isEqualTo(RpcException.class.getName());

    DubboRpcAttributesGetter server = new DubboRpcAttributesGetter(false);
    assertThat(server.getRpcStatusCode(request, null, error)).isNull();
    assertThat(server.getErrorType(request, null, error)).isEqualTo(RpcException.class.getName());
  }

  @Test
  void timeoutWithoutRemotingStatus() {
    DubboRequest request = nativeRequest();
    DubboRpcAttributesGetter client = new DubboRpcAttributesGetter(true);
    RpcException error =
        new RpcException(
            RpcException.TIMEOUT_EXCEPTION, new java.util.concurrent.TimeoutException());

    assertThat(client.getRpcStatusCode(request, null, error)).isNull();
    assertThat(client.getErrorType(request, null, error)).isEqualTo(RpcException.class.getName());
  }

  private static DubboRequest nativeRequest() {
    RpcContext context = mock(RpcContext.class, withSettings().mockMaker(MockMakers.SUBCLASS));
    when(context.getUrl()).thenReturn(new URL("dubbo", "localhost", 20880));
    return DubboRequest.create(new RpcInvocation(), context);
  }

  @ParameterizedTest
  @ValueSource(strings = {"INVALID_ARGUMENT", "INTERNAL"})
  void extractsStatusFromExceptionSubclassForClientAndServer(String statusCode)
      throws ReflectiveOperationException {
    Assumptions.assumeTrue(testLatestDeps(), "StatusRpcException requires Dubbo 3.x");

    Class<?> exceptionClass = Class.forName("org.apache.dubbo.rpc.StatusRpcException");
    Throwable exception =
        mock(
            exceptionClass.asSubclass(Throwable.class),
            withSettings().mockMaker(MockMakers.SUBCLASS));
    assertThat(exception.getClass()).isNotEqualTo(exceptionClass);

    Class<?> codeClass = Class.forName("org.apache.dubbo.rpc.TriRpcStatus$Code");
    @SuppressWarnings({"rawtypes", "unchecked"})
    Object code = Enum.valueOf((Class) codeClass, statusCode);
    Class<?> statusClass = Class.forName("org.apache.dubbo.rpc.TriRpcStatus");
    Object status = statusClass.getMethod("fromCode", codeClass).invoke(null, code);
    Method getStatus = exceptionClass.getMethod("getStatus");
    when(getStatus.invoke(exception)).thenReturn(status);

    assertThat(DubboRpcStatus.getStatusCode(null, exception)).isEqualTo(statusCode);

    DubboRequest request =
        DubboRequest.createForUnknownService(
            mock(RpcInvocation.class, withSettings().mockMaker(MockMakers.SUBCLASS)),
            "service/method",
            null);
    Result response = null;
    for (boolean isClient : new boolean[] {true, false}) {
      assertThat(new DubboRpcAttributesGetter(isClient).getErrorType(request, response, exception))
          .isEqualTo(isClient || "INTERNAL".equals(statusCode) ? statusCode : null);

      SpanStatusBuilder spanStatusBuilder =
          mock(SpanStatusBuilder.class, withSettings().mockMaker(MockMakers.SUBCLASS));
      new DubboRpcSpanStatusExtractor(isClient)
          .extract(spanStatusBuilder, request, response, exception);
      if (isClient || "INTERNAL".equals(statusCode)) {
        verify(spanStatusBuilder).setStatus(StatusCode.ERROR);
      } else {
        verifyNoInteractions(spanStatusBuilder);
      }
    }
  }
}
