/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.ratpack.v1_4.httpclient.server;

import io.opentelemetry.instrumentation.ratpack.server.AbstractRatpackRoutesTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.junit.jupiter.api.extension.RegisterExtension;
import ratpack.server.RatpackServerSpec;

class RatpackRoutesTest extends AbstractRatpackRoutesTest {

  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes("io.opentelemetry.netty-4.1")
          .build();

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected void configure(RatpackServerSpec serverSpec) {}

  @Override
  protected boolean hasHandlerSpan() {
    return true;
  }
}
