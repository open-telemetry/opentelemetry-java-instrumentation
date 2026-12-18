/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.boot.autoconfigure.internal.resources;

import static io.opentelemetry.semconv.TelemetryAttributes.TELEMETRY_DISTRO_NAME;
import static io.opentelemetry.semconv.TelemetryAttributes.TELEMETRY_DISTRO_VERSION;
import static java.util.Objects.requireNonNull;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.instrumentation.api.internal.EmbeddedInstrumentationProperties;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties;
import io.opentelemetry.sdk.autoconfigure.spi.ResourceProvider;
import io.opentelemetry.sdk.resources.Resource;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public class DistroVersionResourceProvider implements ResourceProvider {

  public static final String VERSION =
      requireNonNull(
          EmbeddedInstrumentationProperties.findVersion(
              "io.opentelemetry.spring-boot-autoconfigure"));

  @Override
  public Resource createResource(ConfigProperties config) {
    return get();
  }

  static Resource get() {
    return Resource.create(
        Attributes.of(
            TELEMETRY_DISTRO_NAME,
            "opentelemetry-spring-boot-starter",
            TELEMETRY_DISTRO_VERSION,
            VERSION));
  }
}
