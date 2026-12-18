/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.nats.v2_17;

import static org.assertj.core.api.Assertions.assertThat;

import io.nats.client.Options;
import io.nats.client.impl.OpenTelemetryDispatcherFactory;
import io.opentelemetry.api.OpenTelemetry;
import org.junit.jupiter.api.Test;

class NatsTelemetryTest {

  @Test
  void instrumentOptionsBuilder() {
    NatsTelemetry telemetry = NatsTelemetry.create(OpenTelemetry.noop());
    Options.Builder options = Options.builder();

    assertThat(telemetry.instrument(options)).isSameAs(options);
    assertThat(options.build().getDispatcherFactory())
        .isInstanceOf(OpenTelemetryDispatcherFactory.class);
  }

  @Test
  @SuppressWarnings("deprecation")
  void configureOptionsBuilder() {
    NatsTelemetry telemetry = NatsTelemetry.create(OpenTelemetry.noop());
    Options.Builder options = Options.builder();

    assertThat(telemetry.configure(options)).isSameAs(options);
    assertThat(options.build().getDispatcherFactory())
        .isInstanceOf(OpenTelemetryDispatcherFactory.class);
  }
}
