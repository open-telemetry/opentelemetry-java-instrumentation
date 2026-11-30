/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import io.opentelemetry.instrumentation.testing.util.ExperimentalAttributeAssertions;

class ExperimentalTestHelper {
  static ExperimentalAttributeAssertions experimentalAssertions() {
    return new ExperimentalAttributeAssertions(
        Boolean.getBoolean("otel.instrumentation.grpc.experimental-span-attributes"));
  }

  private ExperimentalTestHelper() {}
}
