/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.hibernate.v4_0;

import static io.opentelemetry.javaagent.instrumentation.hibernate.ExperimentalTestHelper.EXPERIMENTAL_ATTRIBUTES;
import static io.opentelemetry.javaagent.instrumentation.hibernate.ExperimentalTestHelper.sameExperimentalSessionIdAs;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.testing.trace.TestSpanData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class ExperimentalTestHelperTest {
  @Test
  void matchesReferenceSessionIdWhenEnabled() {
    assumeTrue(EXPERIMENTAL_ATTRIBUTES);

    assertThat(spanWithSessionId("generated-id"))
        .hasAttributesSatisfyingExactly(
            sameExperimentalSessionIdAs(spanWithSessionId("generated-id")));
  }

  @Test
  void rejectsMissingReferenceSessionIdWhenEnabled() {
    assumeTrue(EXPERIMENTAL_ATTRIBUTES);

    assertThatThrownBy(
            () ->
                assertThat(spanWithSessionId(null))
                    .hasAttributesSatisfyingExactly(
                        sameExperimentalSessionIdAs(spanWithSessionId(null))))
        .isInstanceOf(AssertionError.class);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = "different-id")
  void rejectsNonMatchingSessionIdWhenEnabled(String targetId) {
    assumeTrue(EXPERIMENTAL_ATTRIBUTES);

    assertThatThrownBy(
            () ->
                assertThat(spanWithSessionId(targetId))
                    .hasAttributesSatisfyingExactly(
                        sameExperimentalSessionIdAs(spanWithSessionId("generated-id"))))
        .isInstanceOf(AssertionError.class);
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(strings = "generated-id")
  void requiresTargetAbsenceWhenDisabled(String referenceId) {
    assumeFalse(EXPERIMENTAL_ATTRIBUTES);
    SpanData referenceSpan = spanWithSessionId(referenceId);

    assertThat(spanWithSessionId(null))
        .hasAttributesSatisfyingExactly(sameExperimentalSessionIdAs(referenceSpan));
    assertThatThrownBy(
            () ->
                assertThat(spanWithSessionId("generated-id"))
                    .hasAttributesSatisfyingExactly(sameExperimentalSessionIdAs(referenceSpan)))
        .isInstanceOf(AssertionError.class);
  }

  private static SpanData spanWithSessionId(String sessionId) {
    return TestSpanData.builder()
        .setName("test")
        .setSpanContext(SpanContext.getInvalid())
        .setKind(SpanKind.INTERNAL)
        .setStatus(StatusData.unset())
        .setHasEnded(true)
        .setStartEpochNanos(0)
        .setEndEpochNanos(1)
        .setAttributes(Attributes.builder().put("hibernate.session_id", sessionId).build())
        .build();
  }
}
