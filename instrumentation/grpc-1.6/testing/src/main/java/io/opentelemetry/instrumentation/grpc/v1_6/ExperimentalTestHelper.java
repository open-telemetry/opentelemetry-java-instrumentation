/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import java.util.function.Consumer;

class ExperimentalTestHelper {
  private static final boolean EXPERIMENTAL_ATTRIBUTES =
      Boolean.getBoolean("otel.instrumentation.grpc.experimental-span-attributes");

  static boolean captureExperimentalSpanAttributes(InstrumentationExtension testing) {
    return testing instanceof AgentInstrumentationExtension
        ? EXPERIMENTAL_ATTRIBUTES
        : Boolean.getBoolean("test.captureExperimentalSpanAttributes");
  }

  static AttributeAssertion experimentalSatisfies(
      boolean captureExperimentalSpanAttributes,
      AttributeKey<Long> key,
      Consumer<? super Long> assertion) {
    return captureExperimentalSpanAttributes
        ? satisfies(key, val -> val.satisfies(assertion::accept))
        : equalTo(key, null);
  }

  private ExperimentalTestHelper() {}
}
