/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.semconv.http.internal;

import static io.opentelemetry.instrumentation.api.internal.HttpConstants._OTHER;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD_ORIGINAL;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.api.common.AttributesBuilder;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * Sets the HTTP request method attributes.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class HttpRequestMethodAttributes {

  /** Sets the method attributes and returns whether the method is in the known-method set. */
  @CanIgnoreReturnValue
  public static boolean set(
      AttributesBuilder attributes, @Nullable String method, Set<String> knownMethods) {
    if (method == null) {
      return false;
    }
    boolean known = knownMethods.contains(method);
    attributes.put(HTTP_REQUEST_METHOD, known ? method : _OTHER);
    if (!known && !_OTHER.equals(method)) {
      attributes.put(HTTP_REQUEST_METHOD_ORIGINAL, method);
    }
    return known;
  }

  private HttpRequestMethodAttributes() {}
}
