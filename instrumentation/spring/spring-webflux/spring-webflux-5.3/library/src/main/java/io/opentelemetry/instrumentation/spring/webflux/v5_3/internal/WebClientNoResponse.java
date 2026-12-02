/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3.internal;

import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;

import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class WebClientNoResponse {

  private static final ContextKey<Boolean> NO_RESPONSE = ContextKey.named("webclient-no-response");

  private static final AttributesExtractor<ClientRequest, ClientResponse> ATTRIBUTES_EXTRACTOR =
      new AttributesExtractor<ClientRequest, ClientResponse>() {
        @Override
        public void onStart(
            AttributesBuilder attributes, Context parentContext, ClientRequest request) {}

        @Override
        public void onEnd(
            AttributesBuilder attributes,
            Context context,
            ClientRequest request,
            @Nullable ClientResponse response,
            @Nullable Throwable error) {
          if (Boolean.TRUE.equals(context.get(NO_RESPONSE))) {
            attributes.put(ERROR_TYPE, "no_response");
          }
        }
      };

  private WebClientNoResponse() {}

  public static Context mark(Context context) {
    return context.with(NO_RESPONSE, true);
  }

  public static AttributesExtractor<ClientRequest, ClientResponse> attributesExtractor() {
    return ATTRIBUTES_EXTRACTOR;
  }
}
