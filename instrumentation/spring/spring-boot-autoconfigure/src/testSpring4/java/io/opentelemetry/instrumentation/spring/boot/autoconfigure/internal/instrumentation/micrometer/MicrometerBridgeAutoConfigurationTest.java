/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.boot.autoconfigure.internal.instrumentation.micrometer;

import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.instrumentation.spring.boot.autoconfigure.internal.AbstractMicrometerBridgeAutoConfigurationTest;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.MetricsAutoConfiguration;
import org.springframework.boot.micrometer.metrics.autoconfigure.export.simple.SimpleMetricsExportAutoConfiguration;

class MicrometerBridgeAutoConfigurationTest extends AbstractMicrometerBridgeAutoConfigurationTest {

  @Override
  protected AutoConfigurations autoConfigurations() {
    return AutoConfigurations.of(MicrometerBridgeSpringBoot4AutoConfiguration.class);
  }

  @Override
  protected Class<?> getMetricsAutoConfigurationClass() {
    return MetricsAutoConfiguration.class;
  }

  @Override
  protected Class<?> getSimpleMetricsExportAutoConfigurationClass() {
    return SimpleMetricsExportAutoConfiguration.class;
  }

  @Override
  protected Class<?> getCompositeMeterRegistryAutoConfigurationClass() {
    return CompositeMeterRegistryAutoConfiguration.class;
  }

  @Override
  protected Class<?> getMeterRegistryClass() {
    return MeterRegistry.class;
  }
}
