/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3.internal;

import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientResponse;

/**
 * The outcome of a Spring WebClient exchange.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class WebClientResponse {
  private static final WebClientResponse NO_RESPONSE = new WebClientResponse(null, "no_response");
  private static final WebClientResponse CANCELLED = new WebClientResponse(null, "cancelled");

  @Nullable private final ClientResponse response;
  @Nullable private final String errorType;

  static WebClientResponse fromResponse(ClientResponse response) {
    return new WebClientResponse(response, null);
  }

  static WebClientResponse noResponse() {
    return NO_RESPONSE;
  }

  static WebClientResponse cancelled() {
    return CANCELLED;
  }

  private WebClientResponse(@Nullable ClientResponse response, @Nullable String errorType) {
    this.response = response;
    this.errorType = errorType;
  }

  @Nullable
  String getErrorType() {
    return errorType;
  }

  /** Returns the underlying Spring response, or null for empty completion or cancellation. */
  @Nullable
  public ClientResponse getResponse() {
    return response;
  }
}
