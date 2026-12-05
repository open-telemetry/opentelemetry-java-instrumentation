/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webflux.v5_3.internal;

import static java.util.Objects.requireNonNull;

import io.opentelemetry.instrumentation.spring.webflux.v5_3.WebClientResponse;
import javax.annotation.Nullable;
import org.springframework.web.reactive.function.client.ClientResponse;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class WebClientResponseUtil {
  @Nullable private static Factory factory;

  /**
   * This class is internal and is hence not for public use. Its APIs are unstable and can change at
   * any time.
   */
  public interface Factory {
    WebClientResponse create(@Nullable ClientResponse response);
  }

  public static void setFactory(Factory factory) {
    WebClientResponseUtil.factory = factory;
  }

  public static WebClientResponse fromResponse(ClientResponse response) {
    return Outcomes.FACTORY.create(response);
  }

  public static WebClientResponse cancelled() {
    return Outcomes.CANCELLED;
  }

  public static WebClientResponse noResponse() {
    return Outcomes.NO_RESPONSE;
  }

  public static boolean isNoResponse(WebClientResponse response) {
    return response == Outcomes.NO_RESPONSE;
  }

  @Nullable
  public static String getErrorType(WebClientResponse response) {
    if (response == Outcomes.NO_RESPONSE) {
      return "no_response";
    }
    return response == Outcomes.CANCELLED ? "cancelled" : null;
  }

  private WebClientResponseUtil() {}

  // Initialize separately from the bridge so either class can be initialized first.
  private static final class Outcomes {
    private static final Factory FACTORY = initializeFactory();
    private static final WebClientResponse CANCELLED = FACTORY.create(null);
    private static final WebClientResponse NO_RESPONSE = FACTORY.create(null);

    private static Factory initializeFactory() {
      try {
        Class.forName(
            WebClientResponse.class.getName(), true, WebClientResponse.class.getClassLoader());
      } catch (ClassNotFoundException e) {
        throw new IllegalStateException(e);
      }
      return requireNonNull(factory);
    }
  }
}
