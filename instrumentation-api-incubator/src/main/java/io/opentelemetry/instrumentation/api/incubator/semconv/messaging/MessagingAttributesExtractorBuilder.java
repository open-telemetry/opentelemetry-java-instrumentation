/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.messaging;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import javax.annotation.Nullable;

/** A builder of {@link MessagingAttributesExtractor}. */
public final class MessagingAttributesExtractorBuilder<REQUEST, RESPONSE> {

  final MessagingAttributesGetter<REQUEST, RESPONSE> getter;
  private final MessagingOperationType operationType;
  private final String operationName;
  @Nullable IncludeExclude headers;

  MessagingAttributesExtractorBuilder(
      MessagingAttributesGetter<REQUEST, RESPONSE> getter,
      MessagingOperationType operationType,
      String operationName) {
    this.getter = getter;
    this.operationType = operationType;
    this.operationName = operationName;
  }

  /**
   * Configures which message headers are captured as span attributes.
   *
   * <p>Header values are captured under the {@code messaging.header.<name>} attribute key, where
   * {@code <name>} is the header name with its original spelling, including dashes.
   *
   * <p>Selector patterns are matched case-sensitively. {@code ?} matches one character and {@code
   * *} matches any number of characters, including none. Excluded patterns take precedence over
   * included patterns. A selector with no included patterns captures every header that is not
   * excluded, and an {@linkplain IncludeExclude#isEmpty() empty} selector captures no headers.
   * Exact included names are looked up directly, so those lookups follow the underlying messaging
   * library's header-name case sensitivity.
   *
   * <p>Header names that are not listed as exact included names are resolved through {@link
   * MessagingAttributesGetter#getMessageHeaderNames(Object)}, so wildcard and exclude-only
   * selectors only capture headers when the getter implements that method.
   */
  @CanIgnoreReturnValue
  public MessagingAttributesExtractorBuilder<REQUEST, RESPONSE> setHeaders(IncludeExclude headers) {
    this.headers = headers.isEmpty() ? null : headers;
    return this;
  }

  /**
   * Returns a new {@link MessagingAttributesExtractor} with the settings of this {@link
   * MessagingAttributesExtractorBuilder}.
   */
  public AttributesExtractor<REQUEST, RESPONSE> build() {
    return new MessagingAttributesExtractor<>(getter, operationType, operationName, headers);
  }
}
