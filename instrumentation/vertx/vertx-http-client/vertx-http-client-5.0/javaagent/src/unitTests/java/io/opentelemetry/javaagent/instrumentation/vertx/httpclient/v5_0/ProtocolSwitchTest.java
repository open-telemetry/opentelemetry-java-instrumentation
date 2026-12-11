/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v5_0;

import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.javaagent.instrumentation.vertx.httpclient.common.v3_0.Contexts;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpVersion;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ProtocolSwitchTest {

  @ParameterizedTest
  @CsvSource({"200,true", "201,false", "407,false"})
  void http3ConnectEndsOnlyOnAcceptance(int status, boolean accepted) {
    HttpVersion http3 =
        Arrays.stream(HttpVersion.values())
            .filter(version -> version.name().equals("HTTP_3"))
            .findFirst()
            .orElse(null);
    assumeTrue(http3 != null);
    HttpClientRequest request = mock(HttpClientRequest.class);
    HttpClientResponse response = mock(HttpClientResponse.class);
    Contexts contexts = mock(Contexts.class);
    VertxClientSingletons.CONTEXTS.set(request, contexts);
    when(request.getMethod()).thenReturn(HttpMethod.CONNECT);
    when(response.statusCode()).thenReturn(status);
    when(response.version()).thenReturn(http3);

    HttpRequestInstrumentation.ProtocolSwitchAdvice.onEnter(request, response, false);

    if (accepted) {
      verify(contexts).end(VertxClientSingletons.instrumenter(), request, response, null);
    } else {
      verify(contexts, never()).end(VertxClientSingletons.instrumenter(), request, response, null);
    }
  }

  @Test
  @SuppressWarnings("unchecked")
  void failureAfterSwitchingHeadersRetainsResponse() {
    HttpClientRequest request = mock(HttpClientRequest.class);
    HttpClientResponse response = mock(HttpClientResponse.class);
    Context context = Context.root();
    Contexts contexts = new Contexts(context, context);
    VertxClientSingletons.CONTEXTS.set(request, contexts);
    when(response.statusCode()).thenReturn(101);
    Scope scope =
        HttpRequestInstrumentation.HandleResponseAdvice.handleResponseEnter(request, response);
    HttpRequestInstrumentation.HandleResponseAdvice.handleResponseExit(scope);

    Instrumenter<HttpClientRequest, HttpClientResponse> instrumenter = mock(Instrumenter.class);
    Throwable failure = new IllegalStateException("failure");
    contexts.end(instrumenter, request, null, failure);
    verify(instrumenter).end(context, request, response, failure);
  }
}
