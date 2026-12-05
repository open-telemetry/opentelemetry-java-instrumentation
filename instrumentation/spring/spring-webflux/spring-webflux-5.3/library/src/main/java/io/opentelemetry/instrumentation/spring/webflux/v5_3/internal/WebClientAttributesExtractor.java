/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3.internal;

import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.internal.SpanKey;
import io.opentelemetry.instrumentation.api.internal.SpanKeyProvider;
import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class WebClientAttributesExtractor
    implements AttributesExtractor<ClientRequest, WebClientResponse>, SpanKeyProvider {
  private final AttributesExtractor<ClientRequest, ClientResponse> delegate;

  public WebClientAttributesExtractor(AttributesExtractor<ClientRequest, ClientResponse> delegate) {
    this.delegate = delegate;
  }

  @Override
  public void onStart(AttributesBuilder attributes, Context parentContext, ClientRequest request) {
    delegate.onStart(attributes, parentContext, request);
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      ClientRequest request,
      @Nullable WebClientResponse response,
      @Nullable Throwable error) {
    delegate.onEnd(
        attributes, context, request, response == null ? null : response.response(), error);
  }

  @Nullable
  @Override
  public SpanKey internalGetSpanKey() {
    return delegate instanceof SpanKeyProvider
        ? ((SpanKeyProvider) delegate).internalGetSpanKey()
        : null;
  }
}
