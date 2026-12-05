/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3.internal;

import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientResponse;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class WebClientResponse {
  private static final String NO_RESPONSE_ERROR_TYPE = "no_response";
  private static final WebClientResponse CANCELLED = new WebClientResponse(null, "cancelled");
  private static final WebClientResponse NO_RESPONSE =
      new WebClientResponse(null, NO_RESPONSE_ERROR_TYPE);

  @Nullable private final ClientResponse response;
  @Nullable private final String errorType;

  private WebClientResponse(@Nullable ClientResponse response, @Nullable String errorType) {
    this.response = response;
    this.errorType = errorType;
  }

  public static WebClientResponse fromResponse(ClientResponse response) {
    return new WebClientResponse(response, null);
  }

  public static WebClientResponse cancelled() {
    return CANCELLED;
  }

  public static WebClientResponse noResponse() {
    return NO_RESPONSE;
  }

  @Nullable
  public ClientResponse response() {
    return response;
  }

  @Nullable
  String getErrorType() {
    return errorType;
  }

  boolean isNoResponse() {
    return NO_RESPONSE_ERROR_TYPE.equals(errorType);
  }
}
