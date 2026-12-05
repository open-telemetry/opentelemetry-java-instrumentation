/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.webflux.v5_0.client;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.SpringWebfluxClientTelemetry;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.WebClientResponse;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.internal.WebClientTracingFilter;
import io.opentelemetry.javaagent.bootstrap.internal.JavaagentHttpClientInstrumenters;
import java.util.List;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;

public class WebClientHelper {

  private static final WebClientTracingFilter filterFactory =
      (WebClientTracingFilter)
          SpringWebfluxClientTelemetry.create(OpenTelemetry.noop()).createFilter();

  private static final Instrumenter<ClientRequest, WebClientResponse> instrumenter =
      JavaagentHttpClientInstrumenters.create(
          filterFactory.newInstrumenterBuilder(
              "io.opentelemetry.spring-webflux-5.0",
              GlobalOpenTelemetry.get(),
              HttpProtocolVersion.CLIENT_RESPONSE_PROTOCOL_VERSION::get));

  public static void addFilter(List<ExchangeFilterFunction> exchangeFilterFunctions) {
    for (ExchangeFilterFunction filterFunction : exchangeFilterFunctions) {
      if (filterFunction instanceof WebClientTracingFilter) {
        return;
      }
    }
    exchangeFilterFunctions.add(
        filterFactory.newFilter(instrumenter, GlobalOpenTelemetry.get().getPropagators()));
  }

  private WebClientHelper() {}
}
