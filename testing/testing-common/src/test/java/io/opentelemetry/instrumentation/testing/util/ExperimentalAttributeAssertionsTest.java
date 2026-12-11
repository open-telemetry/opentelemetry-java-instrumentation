/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.util;

import static io.opentelemetry.api.common.AttributeKey.longKey;
import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import io.opentelemetry.sdk.testing.trace.TestSpanData;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junitpioneer.jupiter.ClearSystemProperty;
import org.junitpioneer.jupiter.SetSystemProperty;

class ExperimentalAttributeAssertionsTest {
  @Test
  @SetSystemProperty(key = "test.experimental.attributes", value = "true")
  void readsEnabledSystemProperty() {
    ExperimentalAttributeAssertions experimental =
        ExperimentalAttributeAssertions.fromSystemProperty("test.experimental.attributes");
    assertThat(span(Attributes.of(stringKey("tag"), "TagA")))
        .hasAttributesSatisfyingExactly(experimental.equalTo(stringKey("tag"), "TagA"));
  }

  @Test
  @SetSystemProperty(key = "test.experimental.attributes", value = "false")
  void readsDisabledSystemProperty() {
    ExperimentalAttributeAssertions experimental =
        ExperimentalAttributeAssertions.fromSystemProperty("test.experimental.attributes");
    assertThat(span(Attributes.empty()))
        .hasAttributesSatisfyingExactly(experimental.equalTo(stringKey("tag"), "TagA"));
  }

  @Test
  @ClearSystemProperty(key = "test.experimental.attributes")
  void defaultsMissingSystemPropertyToDisabled() {
    ExperimentalAttributeAssertions experimental =
        ExperimentalAttributeAssertions.fromSystemProperty("test.experimental.attributes");
    assertThat(span(Attributes.empty()))
        .hasAttributesSatisfyingExactly(experimental.equalTo(stringKey("tag"), "TagA"));
  }

  @ParameterizedTest
  @MethodSource("assertions")
  void checksValueWhenEnabled(AttributeAssertion assertion, Attributes matching, Attributes wrong) {
    assertThat(span(matching)).hasAttributesSatisfyingExactly(assertion);
    assertThatThrownBy(() -> assertThat(span(wrong)).hasAttributesSatisfyingExactly(assertion))
        .isInstanceOf(AssertionError.class);
  }

  @ParameterizedTest
  @MethodSource("disabledAssertions")
  void requiresAbsenceWhenDisabled(AttributeAssertion assertion, Attributes unexpected) {
    assertThat(span(Attributes.empty())).hasAttributesSatisfyingExactly(assertion);
    assertThatThrownBy(() -> assertThat(span(unexpected)).hasAttributesSatisfyingExactly(assertion))
        .isInstanceOf(AssertionError.class);
  }

  private static Stream<Arguments> assertions() {
    ExperimentalAttributeAssertions experimental = new ExperimentalAttributeAssertions(true);
    return Stream.of(
        argumentSet(
            "exact value",
            experimental.equalTo(stringKey("tag"), "TagA"),
            Attributes.of(stringKey("tag"), "TagA"),
            Attributes.of(stringKey("tag"), "TagB")),
        argumentSet(
            "integer literal for long key",
            experimental.equalTo(longKey("count"), 0),
            Attributes.of(longKey("count"), 0L),
            Attributes.of(longKey("count"), 1L)),
        argumentSet(
            "numeric predicate",
            experimental.satisfies(longKey("count"), val -> val.isGreaterThan(0)),
            Attributes.of(longKey("count"), 1L),
            Attributes.of(longKey("count"), 0L)),
        argumentSet(
            "long presence",
            experimental.present(longKey("offset")),
            Attributes.of(longKey("offset"), 0L),
            Attributes.empty()),
        argumentSet(
            "string presence",
            experimental.present(stringKey("broker")),
            Attributes.of(stringKey("broker"), "localhost"),
            Attributes.empty()));
  }

  private static Stream<Arguments> disabledAssertions() {
    ExperimentalAttributeAssertions experimental = new ExperimentalAttributeAssertions(false);
    return Stream.of(
        argumentSet(
            "exact value",
            experimental.equalTo(stringKey("tag"), "TagA"),
            Attributes.of(stringKey("tag"), "TagA")),
        argumentSet(
            "integer literal for long key",
            experimental.equalTo(longKey("count"), 0),
            Attributes.of(longKey("count"), 0L)),
        argumentSet(
            "numeric predicate is not evaluated",
            experimental.satisfies(
                longKey("count"),
                val -> {
                  throw new IllegalStateException("disabled predicate ran");
                }),
            Attributes.of(longKey("count"), 1L)),
        argumentSet(
            "presence",
            experimental.present(stringKey("broker")),
            Attributes.of(stringKey("broker"), "localhost")));
  }

  private static SpanData span(Attributes attributes) {
    return TestSpanData.builder()
        .setName("test")
        .setKind(SpanKind.INTERNAL)
        .setStatus(StatusData.unset())
        .setHasEnded(true)
        .setStartEpochNanos(0)
        .setEndEpochNanos(1)
        .setAttributes(attributes)
        .setTotalAttributeCount(attributes.size())
        .build();
  }
}
