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

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.WebClientResponse;
import io.opentelemetry.instrumentation.spring.webflux.v5_3.WebClientResponseUtil;
import java.util.concurrent.atomic.AtomicBoolean;
import org.reactivestreams.Subscription;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import reactor.core.CoreSubscriber;

// Based on Spring Cloud Sleuth's WebClientTracerSubscriber. Comparison source:
// https://github.com/spring-attic/spring-cloud-sleuth/blob/v2.2.0.RELEASE/spring-cloud-sleuth-core/src/main/java/org/springframework/cloud/sleuth/instrument/web/client/TraceWebClientBeanPostProcessor.java#L245-L386
final class TraceWebClientSubscriber implements CoreSubscriber<ClientResponse> {

  private final Instrumenter<ClientRequest, WebClientResponse> instrumenter;
  private final ClientRequest request;
  private final CoreSubscriber<? super ClientResponse> actual;
  private final reactor.util.context.Context reactorContext;
  private final Context otelClientContext;
  private final Context otelParentContext;

  private final AtomicBoolean ended = new AtomicBoolean();

  TraceWebClientSubscriber(
      Instrumenter<ClientRequest, WebClientResponse> instrumenter,
      ClientRequest request,
      CoreSubscriber<? super ClientResponse> actual,
      Context otelClientContext,
      Context otelParentContext) {
    this.instrumenter = instrumenter;
    this.request = request;
    this.actual = actual;
    this.reactorContext = actual.currentContext();
    this.otelClientContext = otelClientContext;
    this.otelParentContext = otelParentContext;
  }

  @Override
  public void onSubscribe(Subscription subscription) {
    this.actual.onSubscribe(subscription);
  }

  @Override
  public void onNext(ClientResponse response) {
    if (ended.compareAndSet(false, true)) {
      instrumenter.end(
          otelClientContext, request, WebClientResponseUtil.fromResponse(response), null);
    }
    try (Scope ignored = otelParentContext.makeCurrent()) {
      this.actual.onNext(response);
    }
  }

  @Override
  public void onError(Throwable t) {
    if (ended.compareAndSet(false, true)) {
      instrumenter.end(otelClientContext, request, null, t);
    }
    try (Scope ignored = otelParentContext.makeCurrent()) {
      this.actual.onError(t);
    }
  }

  @Override
  public void onComplete() {
    if (ended.compareAndSet(false, true)) {
      instrumenter.end(otelClientContext, request, WebClientResponseUtil.noResponse(), null);
    }
    try (Scope ignored = otelParentContext.makeCurrent()) {
      this.actual.onComplete();
    }
  }

  void onCancel() {
    if (ended.compareAndSet(false, true)) {
      instrumenter.end(otelClientContext, request, WebClientResponseUtil.cancelled(), null);
    }
  }

  @Override
  public reactor.util.context.Context currentContext() {
    return this.reactorContext;
  }
}
