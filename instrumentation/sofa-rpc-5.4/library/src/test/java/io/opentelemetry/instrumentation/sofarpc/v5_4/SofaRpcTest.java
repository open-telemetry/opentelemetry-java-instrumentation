/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.sofarpc.v5_4;

import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsLogs;
import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsSpanEvents;
import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeSchemaUrl;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD;
import static io.opentelemetry.semconv.RpcAttributes.RPC_STATUS_CODE;
import static io.opentelemetry.semconv.RpcAttributes.RPC_SYSTEM_NAME;
import static java.util.Collections.singletonList;

import com.alipay.sofa.rpc.common.RemotingConstants;
import com.alipay.sofa.rpc.common.RpcConstants;
import com.alipay.sofa.rpc.config.AbstractInterfaceConfig;
import com.alipay.sofa.rpc.config.ConsumerConfig;
import com.alipay.sofa.rpc.config.ProviderConfig;
import com.alipay.sofa.rpc.core.exception.RpcErrorType;
import com.alipay.sofa.rpc.core.exception.SofaRpcException;
import com.alipay.sofa.rpc.core.request.SofaRequest;
import com.alipay.sofa.rpc.core.response.SofaResponse;
import com.alipay.sofa.rpc.filter.Filter;
import com.alipay.sofa.rpc.filter.FilterInvoker;
import io.opentelemetry.api.logs.Severity;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.sofarpc.v5_4.api.ErrorService;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.opentelemetry.semconv.SchemaUrls;
import java.util.List;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class SofaRpcTest extends AbstractSofaRpcTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  private final SofaRpcTelemetry telemetry = SofaRpcTelemetry.create(testing.getOpenTelemetry());

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected List<Filter> clientFilters() {
    return singletonList(telemetry.newClientFilter());
  }

  @Override
  protected List<Filter> serverFilters() {
    return singletonList(telemetry.newServerFilter());
  }

  @ParameterizedTest
  @CsvSource({
    "CLIENT, SUCCESS",
    "CLIENT, ERROR_FLAG",
    "CLIENT, ERROR_MESSAGE",
    "CLIENT, RPC_EXCEPTION",
    "CLIENT, APPLICATION_EXCEPTION",
    "SERVER, SUCCESS",
    "SERVER, ERROR_FLAG",
    "SERVER, ERROR_MESSAGE",
    "SERVER, RPC_EXCEPTION",
    "SERVER, APPLICATION_EXCEPTION"
  })
  void synchronousResponseOutcome(Side side, ResponseType responseType) {
    String service = ErrorService.class.getName();
    SofaRequest request = newRequest();
    SofaResponse response = newResponse(responseType);
    AbstractInterfaceConfig<?, ?> config =
        side == Side.CLIENT
            ? new ConsumerConfig<>().setInterfaceId(service).setInJVM(false)
            : new ProviderConfig<>().setInterfaceId(service);
    Filter filter = side == Side.CLIENT ? telemetry.newClientFilter() : telemetry.newServerFilter();
    assertThat(filter.invoke(newInvoker(config, response), request)).isSameAs(response);

    assertResponseOutcome(side, responseType, response, null);
  }

  @ParameterizedTest
  @EnumSource(ResponseType.class)
  void asynchronousResponseOutcome(ResponseType responseType) {
    SofaRequest request = newRequest();
    request.setInvokeType(RpcConstants.INVOKER_TYPE_FUTURE);
    SofaResponse response = newResponse(responseType);
    Throwable callbackException =
        responseType == ResponseType.CALLBACK_EXCEPTION
            ? new SofaRpcException(RpcErrorType.CLIENT_TIMEOUT, "callback error")
            : null;
    ConsumerConfig<?> config =
        new ConsumerConfig<>().setInterfaceId(ErrorService.class.getName()).setInJVM(false);
    Filter filter = telemetry.newClientFilter();
    assertThat(filter.invoke(newInvoker(config, response), request)).isSameAs(response);
    filter.onAsyncResponse(config, request, response, callbackException);

    assertResponseOutcome(Side.CLIENT, responseType, response, callbackException);
  }

  private static SofaRequest newRequest() {
    SofaRequest request = new SofaRequest();
    request.setInterfaceName(ErrorService.class.getName());
    request.setMethodName("throwException");
    return request;
  }

  private static SofaResponse newResponse(ResponseType responseType) {
    SofaResponse response = new SofaResponse();
    response.addResponseProp(
        RemotingConstants.HEAD_RESPONSE_ERROR,
        responseType == ResponseType.SUCCESS || responseType == ResponseType.ERROR_MESSAGE
            ? "false"
            : "true");
    switch (responseType) {
      case SUCCESS:
        response.setAppResponse("success");
        break;
      case ERROR_FLAG:
        break;
      case ERROR_MESSAGE:
        response.setErrorMsg("RPC error");
        break;
      case RPC_EXCEPTION:
        response.setAppResponse(new SofaRpcException(RpcErrorType.SERVER_BUSY, "RPC error"));
        break;
      case APPLICATION_EXCEPTION:
        response.setAppResponse(new IllegalStateException("application error"));
        break;
      case CALLBACK_EXCEPTION:
        response.setAppResponse(new IllegalStateException("response error"));
        break;
    }
    return response;
  }

  @SuppressWarnings("rawtypes")
  private static FilterInvoker newInvoker(
      AbstractInterfaceConfig<?, ?> config, SofaResponse response) {
    return new FilterInvoker(null, null, config) {
      @Override
      public SofaResponse invoke(SofaRequest ignored) {
        return response;
      }
    };
  }

  private void assertResponseOutcome(
      Side side, ResponseType responseType, SofaResponse response, Throwable callbackException) {
    Throwable actualException = null;
    String errorType = null;
    String statusCode = null;
    switch (responseType) {
      case SUCCESS:
        break;
      case ERROR_FLAG:
      case ERROR_MESSAGE:
        errorType = "_OTHER";
        break;
      case RPC_EXCEPTION:
        actualException = (Throwable) response.getAppResponse();
        errorType = Integer.toString(RpcErrorType.SERVER_BUSY);
        statusCode = errorType;
        break;
      case APPLICATION_EXCEPTION:
        actualException = (Throwable) response.getAppResponse();
        errorType = IllegalStateException.class.getName();
        break;
      case CALLBACK_EXCEPTION:
        actualException = callbackException;
        errorType = Integer.toString(RpcErrorType.CLIENT_TIMEOUT);
        statusCode = errorType;
        break;
    }

    String rpcMethod = ErrorService.class.getName() + "/throwException";
    String expectedErrorType = errorType;
    Throwable expectedException = actualException;
    String expectedStatusCode = statusCode;
    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName(rpcMethod)
                    .hasKind(side == Side.CLIENT ? SpanKind.CLIENT : SpanKind.SERVER)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasStatus(expectedErrorType == null ? StatusData.unset() : StatusData.error())
                    .hasException(emitExceptionAsSpanEvents() ? expectedException : null)
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "sofarpc"),
                        equalTo(RPC_METHOD, rpcMethod),
                        equalTo(ERROR_TYPE, expectedErrorType),
                        equalTo(RPC_STATUS_CODE, expectedStatusCode))));

    testing()
        .waitAndAssertMetrics(
            "io.opentelemetry.sofa-rpc-5.4",
            side == Side.CLIENT ? "rpc.client.call.duration" : "rpc.server.call.duration",
            metrics ->
                metrics.anySatisfy(metric ->
                    assertThat(metric)
                        .hasName(
                            side == Side.CLIENT
                                ? "rpc.client.call.duration"
                                : "rpc.server.call.duration")
                        .hasUnit("s")
                        .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                        .hasHistogramPointsSatisfying(point ->
                            point
                                .hasBucketBoundaries(
                                    0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025,
                                    0.05, 0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(RPC_SYSTEM_NAME, "sofarpc"),
                                    equalTo(RPC_METHOD, rpcMethod),
                                    equalTo(ERROR_TYPE, expectedErrorType),
                                    equalTo(RPC_STATUS_CODE, expectedStatusCode)))));
    if (emitExceptionAsLogs()) {
      if (expectedException == null) {
        testing().waitAndAssertLogRecords();
      } else {
        testing()
            .waitAndAssertLogRecords(logRecord ->
                logRecord
                    .hasSeverity(side == Side.CLIENT ? Severity.WARN : Severity.ERROR)
                    .hasEventName(
                        side == Side.CLIENT
                            ? "rpc.client.call.exception"
                            : "rpc.server.call.exception")
                    .hasException(expectedException));
      }
    }
  }

  private enum Side {
    CLIENT,
    SERVER
  }

  private enum ResponseType {
    SUCCESS,
    ERROR_FLAG,
    ERROR_MESSAGE,
    RPC_EXCEPTION,
    APPLICATION_EXCEPTION,
    CALLBACK_EXCEPTION
  }
}
