/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

// Includes work from:
/*
 * Copyright 2013-2019 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3.internal;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.instrumentation.api.incubator.builder.internal.DefaultHttpClientInstrumenterBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.CoreSubscriber;
import reactor.core.publisher.Mono;

// Based on Spring Cloud Sleuth's TraceExchangeFilterFunction. Comparison source:
// https://github.com/spring-attic/spring-cloud-sleuth/blob/v2.2.0.RELEASE/spring-cloud-sleuth-core/src/main/java/org/springframework/cloud/sleuth/instrument/web/client/TraceWebClientBeanPostProcessor.java#L112-L386

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class WebClientTracingFilter implements ExchangeFilterFunction {

  private final Instrumenter<ClientRequest, WebClientResponse> instrumenter;
  private final ContextPropagators propagators;

  public WebClientTracingFilter(
      Instrumenter<ClientRequest, WebClientResponse> instrumenter, ContextPropagators propagators) {
    this.instrumenter = instrumenter;
    this.propagators = propagators;
  }

  public static DefaultHttpClientInstrumenterBuilder<ClientRequest, WebClientResponse>
      newInstrumenterBuilder(
          String instrumentationName,
          OpenTelemetry openTelemetry,
          ProtocolVersionGetter protocolVersion) {
    return DefaultHttpClientInstrumenterBuilder.create(
            instrumentationName, openTelemetry, new WebClientHttpAttributesGetter(protocolVersion))
        .setSpanStatusExtractorCustomizer(delegate ->
            (spanStatusBuilder, request, response, error) -> {
              if (response == WebClientResponse.noResponse() && error == null) {
                spanStatusBuilder.setStatus(StatusCode.ERROR);
              } else {
                delegate.extract(spanStatusBuilder, request, response, error);
              }
            });
  }

  @Override
  public Mono<ClientResponse> filter(ClientRequest request, ExchangeFunction next) {
    return new MonoWebClientTrace(request, next);
  }

  /**
   * This class is internal and is hence not for public use. Its APIs are unstable and can change at
   * any time.
   */
  public interface ProtocolVersionGetter {
    @Nullable
    String get(ClientResponse response);
  }

  private final class MonoWebClientTrace extends Mono<ClientResponse> {

    private final ExchangeFunction next;
    private final ClientRequest request;

    private MonoWebClientTrace(ClientRequest request, ExchangeFunction next) {
      this.next = next;
      this.request = request;
    }

    @Override
    public void subscribe(CoreSubscriber<? super ClientResponse> subscriber) {
      Context parentContext = Context.current();
      if (!instrumenter.shouldStart(parentContext, request)) {
        next.exchange(request).subscribe(subscriber);
        return;
      }

      Context context = instrumenter.start(parentContext, request);

      ClientRequest.Builder builder = ClientRequest.from(request);
      propagators.getTextMapPropagator().inject(context, builder, HttpHeadersSetter.INSTANCE);

      try (Scope ignored = context.makeCurrent()) {
        Mono<ClientResponse> exchange;
        try {
          exchange = next.exchange(builder.build());
        } catch (Throwable t) {
          instrumenter.end(context, request, null, t);
          throw t;
        }
        TraceWebClientSubscriber tracingSubscriber =
            new TraceWebClientSubscriber(instrumenter, request, subscriber, context, parentContext);
        exchange.doOnCancel(tracingSubscriber::onCancel).subscribe(tracingSubscriber);
      }
    }
  }
}
