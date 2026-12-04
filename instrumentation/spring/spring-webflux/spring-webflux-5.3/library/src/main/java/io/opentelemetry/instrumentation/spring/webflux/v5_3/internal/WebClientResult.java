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
public final class WebClientResult {
  private static final WebClientResult CANCELLED = new WebClientResult(null, false);
  private static final WebClientResult NO_RESPONSE = new WebClientResult(null, true);

  @Nullable private final ClientResponse response;
  private final boolean noResponse;

  private WebClientResult(@Nullable ClientResponse response, boolean noResponse) {
    this.response = response;
    this.noResponse = noResponse;
  }

  public static WebClientResult fromResponse(ClientResponse response) {
    return new WebClientResult(response, false);
  }

  public static WebClientResult cancelled() {
    return CANCELLED;
  }

  public static WebClientResult noResponse() {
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
