/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import java.util.function.Consumer;

class ExperimentalTestHelper {
  static AttributeAssertion experimentalSatisfies(
      boolean captureExperimentalSpanAttributes,
      AttributeKey<Long> key,
      Consumer<? super Long> assertion) {
    return satisfies(
        key,
        val -> {
          if (captureExperimentalSpanAttributes) {
            val.satisfies(assertion::accept);
          }
        });
  }

  private ExperimentalTestHelper() {}
}
