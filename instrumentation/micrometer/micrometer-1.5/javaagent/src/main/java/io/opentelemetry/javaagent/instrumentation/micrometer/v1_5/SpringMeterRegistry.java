/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.micrometer.v1_5;

import static io.opentelemetry.javaagent.instrumentation.micrometer.v1_5.MicrometerSingletons.meterRegistry;

import io.micrometer.core.instrument.composite.CompositeMeterRegistry;

public final class SpringMeterRegistry extends CompositeMeterRegistry {

  public SpringMeterRegistry() {
    add(meterRegistry());
  }

  @Override
  public void close() {
    // Spring owns this composite, but the agent owns its shared delegate.
    remove(meterRegistry());
    super.close();
  }
}
