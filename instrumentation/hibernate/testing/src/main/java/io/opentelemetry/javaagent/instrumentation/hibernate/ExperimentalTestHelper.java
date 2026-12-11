/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.hibernate;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.function.Consumer;
import javax.annotation.Nullable;

public class ExperimentalTestHelper {
  public static final boolean EXPERIMENTAL_ATTRIBUTES =
      Boolean.getBoolean("otel.instrumentation.hibernate.experimental-span-attributes");

  @Nullable
  public static String experimental(@Nullable String value) {
    if (EXPERIMENTAL_ATTRIBUTES) {
      return value;
    }
    return null;
  }

  public static AttributeAssertion experimentalSatisfies(
      AttributeKey<String> key, Consumer<? super String> assertion) {
    return satisfies(
        key,
        val -> {
          if (EXPERIMENTAL_ATTRIBUTES) {
            val.satisfies(assertion::accept);
          }
        });
  }

  public static AttributeAssertion sameExperimentalSessionIdAs(SpanData referenceSpan) {
    return satisfies(
        stringKey("hibernate.session_id"),
        val -> {
          if (EXPERIMENTAL_ATTRIBUTES) {
            String sessionId = referenceSpan.getAttributes().get(stringKey("hibernate.session_id"));
            assertThat(sessionId).isNotNull();
            val.isEqualTo(sessionId);
          } else {
            val.isNull();
          }
        });
  }

  private ExperimentalTestHelper() {}
}
