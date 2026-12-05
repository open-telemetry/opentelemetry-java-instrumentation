/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3;

import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientResponse;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class WebClientResponseUtil {
  private static final WebClientResponse CANCELLED = new WebClientResponse(null);
  private static final WebClientResponse NO_RESPONSE = new WebClientResponse(null);

  public static WebClientResponse fromResponse(ClientResponse response) {
    return new WebClientResponse(response);
  }

  public static WebClientResponse cancelled() {
    return CANCELLED;
  }

  public static WebClientResponse noResponse() {
    return NO_RESPONSE;
  }

  public static boolean isNoResponse(WebClientResponse response) {
    return response == NO_RESPONSE;
  }

  @Nullable
  public static String getErrorType(WebClientResponse response) {
    if (response == NO_RESPONSE) {
      return "no_response";
    }
    return response == CANCELLED ? "cancelled" : null;
  }

  private WebClientResponseUtil() {}
}
