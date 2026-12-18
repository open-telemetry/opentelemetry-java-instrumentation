/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure.internal.properties;

import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;

import io.opentelemetry.api.config.DeclarativeConfigProperties;
import io.opentelemetry.instrumentation.declarative.config.bridge.DeclarativeConfigBridge;
import io.opentelemetry.instrumentation.spring.autoconfigure.internal.EarlyConfig;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties;
import io.opentelemetry.sdk.autoconfigure.spi.internal.DefaultConfigProperties;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.springframework.core.env.Environment;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 *
 * <p>Provides scalar and string-list instrumentation configuration from the Spring environment
 * before the application context and its configuration provider exist.
 */
public final class EarlyInstrumentationConfig {

  public static DeclarativeConfigProperties create(Environment environment) {
    ConfigProperties properties = new EnvironmentConfigProperties(environment);
    if (EarlyConfig.isDeclarativeConfig(environment)) {
      return DeclarativeConfigBridge.createFlattenedProperties(
          properties, "otel.instrumentation/development.");
    }
    return DeclarativeConfigBridge.createInstrumentationConfig(properties)
        .getInstrumentationConfig();
  }

  private EarlyInstrumentationConfig() {}

  private static final class EnvironmentConfigProperties implements ConfigProperties {
    private final Environment environment;

    private EnvironmentConfigProperties(Environment environment) {
      this.environment = environment;
    }

    @Nullable
    @Override
    public String getString(String name) {
      return environment.getProperty(name);
    }

    @Nullable
    @Override
    public Boolean getBoolean(String name) {
      return environment.getProperty(name, Boolean.class);
    }

    @Nullable
    @Override
    public Integer getInt(String name) {
      return environment.getProperty(name, Integer.class);
    }

    @Nullable
    @Override
    public Long getLong(String name) {
      return environment.getProperty(name, Long.class);
    }

    @Nullable
    @Override
    public Double getDouble(String name) {
      return environment.getProperty(name, Double.class);
    }

    @Override
    public List<String> getList(String name) {
      List<String> values = new ArrayList<>();
      String value = getString(name);
      if (value != null) {
        for (String item : value.split(",")) {
          addItem(values, item);
        }
      } else {
        for (int i = 0; ; i++) {
          String item = getString(name + "[" + i + "]");
          if (item == null) {
            break;
          }
          addItem(values, item);
        }
      }
      return values;
    }

    private static void addItem(List<String> values, String item) {
      item = item.trim();
      if (!item.isEmpty()) {
        values.add(item);
      }
    }

    @Nullable
    @Override
    public Duration getDuration(String name) {
      String value = getString(name);
      return value == null
          ? null
          : DefaultConfigProperties.createFromMap(singletonMap(name, value)).getDuration(name);
    }

    @Override
    public Map<String, String> getMap(String name) {
      String value = getString(name);
      return value == null
          ? emptyMap()
          : DefaultConfigProperties.createFromMap(singletonMap(name, value)).getMap(name);
    }
  }
}
