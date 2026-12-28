/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.ratpack.v1_4.server;

import io.opentelemetry.instrumentation.ratpack.server.AbstractRatpackErrorContextTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.junit.jupiter.api.extension.RegisterExtension;

class RatpackErrorContextTest extends AbstractRatpackErrorContextTest {

  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes("io.opentelemetry.netty-4.1")
          .build();

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }
}
