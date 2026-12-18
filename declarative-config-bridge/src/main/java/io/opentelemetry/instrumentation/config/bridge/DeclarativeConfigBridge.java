/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.config.bridge;

import io.opentelemetry.api.config.DeclarativeConfigProperties;
import io.opentelemetry.api.incubator.config.ConfigProvider;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties;

/**
 * @deprecated Use {@link
 *     io.opentelemetry.instrumentation.declarative.config.bridge.DeclarativeConfigBridge} instead.
 *     May be removed in the next minor release.
 */
@Deprecated
public final class DeclarativeConfigBridge {

  public static ConfigProvider createInstrumentationConfig(ConfigProperties configProperties) {
    return io.opentelemetry.instrumentation.declarative.config.bridge.DeclarativeConfigBridge
        .createInstrumentationConfig(configProperties);
  }

  public static DeclarativeConfigProperties createComponentProperties(
      ConfigProperties configProperties, String configPropertyPrefix) {
    return io.opentelemetry.instrumentation.declarative.config.bridge.DeclarativeConfigBridge
        .createComponentProperties(configProperties, configPropertyPrefix);
  }

  public static DeclarativeConfigProperties createFlattenedProperties(
      ConfigProperties configProperties, String prefix) {
    return io.opentelemetry.instrumentation.declarative.config.bridge.DeclarativeConfigBridge
        .createFlattenedProperties(configProperties, prefix);
  }

  private DeclarativeConfigBridge() {}
}
