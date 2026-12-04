/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.util;

// SDK calls must stay qualified because this class declares methods with the same names.
// spotless:off
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions;
import io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.LongAssertConsumer;
import org.assertj.core.api.AbstractAssert;

/** Asserts experimental attribute values when enabled and their absence otherwise. */
public final class ExperimentalAttributeAssertions {
  private final boolean enabled;

  public static ExperimentalAttributeAssertions fromSystemProperty(String propertyName) {
    return new ExperimentalAttributeAssertions(Boolean.getBoolean(propertyName));
  }

  public ExperimentalAttributeAssertions(boolean enabled) {
    this.enabled = enabled;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public <T> AttributeAssertion equalTo(AttributeKey<T> key, T value) {
    return OpenTelemetryAssertions.equalTo(key, enabled ? value : null);
  }

  public AttributeAssertion equalTo(AttributeKey<Long> key, int value) {
    return equalTo(key, (long) value);
  }

  public AttributeAssertion satisfies(AttributeKey<Long> key, LongAssertConsumer assertion) {
    return enabled
        ? OpenTelemetryAssertions.satisfies(key, assertion)
        : OpenTelemetryAssertions.equalTo(key, null);
  }

  public AttributeAssertion present(AttributeKey<?> key) {
    if (!enabled) {
      return OpenTelemetryAssertions.equalTo(key, null);
    }
    String name = key.getKey();
    switch (key.getType()) {
      case STRING:
        return OpenTelemetryAssertions.satisfies(
            AttributeKey.stringKey(name), AbstractAssert::isNotNull);
      case BOOLEAN:
        return OpenTelemetryAssertions.satisfies(
            AttributeKey.booleanKey(name), AbstractAssert::isNotNull);
      case LONG:
        return OpenTelemetryAssertions.satisfies(
            AttributeKey.longKey(name), AbstractAssert::isNotNull);
      case DOUBLE:
        return OpenTelemetryAssertions.satisfies(
            AttributeKey.doubleKey(name), AbstractAssert::isNotNull);
      case STRING_ARRAY:
        return OpenTelemetryAssertions.satisfies(
            AttributeKey.stringArrayKey(name), AbstractAssert::isNotNull);
      case BOOLEAN_ARRAY:
        return OpenTelemetryAssertions.satisfies(
            AttributeKey.booleanArrayKey(name), AbstractAssert::isNotNull);
      case LONG_ARRAY:
        return OpenTelemetryAssertions.satisfies(
            AttributeKey.longArrayKey(name), AbstractAssert::isNotNull);
      case DOUBLE_ARRAY:
        return OpenTelemetryAssertions.satisfies(
            AttributeKey.doubleArrayKey(name), AbstractAssert::isNotNull);
      case VALUE:
        return OpenTelemetryAssertions.satisfies(
            AttributeKey.valueKey(name), AbstractAssert::isNotNull);
    }
    throw new IllegalArgumentException("Unsupported attribute type: " + key.getType());
  }
}
// spotless:on
