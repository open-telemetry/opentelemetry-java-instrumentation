/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3.internal;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.instrumentation.api.incubator.builder.internal.DefaultHttpClientInstrumenterBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.WebClientResponse;
import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public interface WebClientTracingFilter extends ExchangeFilterFunction {
  DefaultHttpClientInstrumenterBuilder<ClientRequest, WebClientResponse> newInstrumenterBuilder(
      String instrumentationName,
      OpenTelemetry openTelemetry,
      ProtocolVersionGetter protocolVersion);

  WebClientTracingFilter newFilter(
      Instrumenter<ClientRequest, WebClientResponse> instrumenter, ContextPropagators propagators);

  /**
   * This class is internal and is hence not for public use. Its APIs are unstable and can change at
   * any time.
   */
  interface ProtocolVersionGetter {
    @Nullable
    String get(ClientResponse response);
  }
}
