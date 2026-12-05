/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3;

import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientResponse;

/** The outcome of a Spring WebClient exchange. */
public final class WebClientResponse {
  @Nullable private final ClientResponse response;

  WebClientResponse(@Nullable ClientResponse response) {
    this.response = response;
  }

  /** Returns the underlying Spring response, or null for empty completion or cancellation. */
  @Nullable
  public ClientResponse getResponse() {
    return response;
  }
}
