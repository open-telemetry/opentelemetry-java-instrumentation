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
  private static final boolean EXPERIMENTAL_ATTRIBUTES =
      Boolean.getBoolean("otel.instrumentation.grpc.experimental-span-attributes");

  static AttributeAssertion experimentalLong(String key, Consumer<? super Long> assertion) {
    return satisfies(
        AttributeKey.longKey(key),
        val -> {
          if (EXPERIMENTAL_ATTRIBUTES) {
            val.satisfies(assertion::accept);
          } else {
            val.isNull();
          }
        });
  }

  private ExperimentalTestHelper() {}
}
