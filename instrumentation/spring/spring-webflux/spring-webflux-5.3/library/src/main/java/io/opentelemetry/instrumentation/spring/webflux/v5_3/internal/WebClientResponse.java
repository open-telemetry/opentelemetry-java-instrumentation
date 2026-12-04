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
  private static final WebClientResponse CANCELLED = new WebClientResponse(null, false);
  private static final WebClientResponse NO_RESPONSE = new WebClientResponse(null, true);

  @Nullable private final ClientResponse response;
  private final boolean noResponse;

  private WebClientResponse(@Nullable ClientResponse response, boolean noResponse) {
    this.response = response;
    this.noResponse = noResponse;
  }

  public static WebClientResponse fromResponse(ClientResponse response) {
    return new WebClientResponse(response, false);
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

  public boolean isNoResponse() {
    return noResponse;
  }
}
