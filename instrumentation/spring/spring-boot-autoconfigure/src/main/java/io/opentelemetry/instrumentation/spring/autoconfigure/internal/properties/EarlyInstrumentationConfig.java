/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure.internal.properties;

import static java.util.Collections.emptyList;
import static java.util.Collections.emptyMap;
import static java.util.Collections.emptySet;
import static java.util.Collections.singletonMap;

import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.common.ComponentLoader;
import io.opentelemetry.instrumentation.config.bridge.DeclarativeConfigBridge;
import io.opentelemetry.instrumentation.spring.autoconfigure.internal.EarlyConfig;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties;
import io.opentelemetry.sdk.autoconfigure.spi.internal.DefaultConfigProperties;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import org.springframework.core.convert.ConversionException;
import org.springframework.core.env.ConfigurableEnvironment;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 *
 * <p>Provides scalar and string-list instrumentation configuration before the application context
 * and its SDK configuration provider exist. Like the flat bridge, structured children are lazy
 * views, even when absent, and structured lists and property enumeration are not supported.
 */
public final class EarlyInstrumentationConfig implements DeclarativeConfigProperties {

  private final ConfigurableEnvironment environment;
  private final String prefix;

  public static DeclarativeConfigProperties create(ConfigurableEnvironment environment) {
    if (EarlyConfig.isDeclarativeConfig(environment)) {
      return new EarlyInstrumentationConfig(environment, "otel.instrumentation/development.");
    }
    return DeclarativeConfigBridge.createInstrumentationConfig(
            new EnvironmentConfigProperties(environment))
        .getInstrumentationConfig();
  }

  private EarlyInstrumentationConfig(ConfigurableEnvironment environment, String prefix) {
    this.environment = environment;
    this.prefix = prefix;
  }

  @Nullable
  @Override
  public String getString(String name) {
    return environment.getProperty(prefix + name, String.class);
  }

  @Nullable
  @Override
  public Boolean getBoolean(String name) {
    return environment.getProperty(prefix + name, Boolean.class);
  }

  @Nullable
  @Override
  public Integer getInt(String name) {
    return environment.getProperty(prefix + name, Integer.class);
  }

  @Nullable
  @Override
  public Long getLong(String name) {
    return environment.getProperty(prefix + name, Long.class);
  }

  @Nullable
  @Override
  public Double getDouble(String name) {
    return environment.getProperty(prefix + name, Double.class);
  }

  @Override
  public boolean isString(String name) {
    return getString(name) != null;
  }

  @Override
  public boolean isBoolean(String name) {
    return isType(name, Boolean.class);
  }

  @Override
  public boolean isInt(String name) {
    return isType(name, Integer.class);
  }

  @Override
  public boolean isLong(String name) {
    return isType(name, Long.class);
  }

  @Override
  public boolean isDouble(String name) {
    return isType(name, Double.class);
  }

  private boolean isType(String name, Class<?> type) {
    try {
      return environment.getProperty(prefix + name, type) != null;
    } catch (ConversionException ignored) {
      return false;
    }
  }

  @Nullable
  @Override
  public <T> List<T> getScalarList(String name, Class<T> scalarType) {
    return readList(environment, prefix + name, scalarType);
  }

  @Nullable
  private static <T> List<T> readList(
      ConfigurableEnvironment environment, String name, Class<T> scalarType) {
    if (scalarType != String.class) {
      return null;
    }
    String value = environment.getProperty(name);
    List<T> values = new ArrayList<>();
    if (value != null) {
      for (String item : value.split(",")) {
        addItem(values, item, scalarType);
      }
      return values;
    }
    for (int i = 0; ; i++) {
      String item = environment.getProperty(name + "[" + i + "]");
      if (item == null) {
        return i == 0 ? null : values;
      }
      addItem(values, item, scalarType);
    }
  }

  private static <T> void addItem(List<T> values, String item, Class<T> scalarType) {
    item = item.trim();
    if (!item.isEmpty()) {
      values.add(scalarType.cast(item));
    }
  }

  @Override
  public DeclarativeConfigProperties getStructured(String name) {
    return new EarlyInstrumentationConfig(environment, prefix + name + ".");
  }

  @Nullable
  @Override
  public List<DeclarativeConfigProperties> getStructuredList(String name) {
    return null;
  }

  @Override
  public Set<String> getPropertyKeys() {
    return emptySet();
  }

  @Override
  public ComponentLoader getComponentLoader() {
    return ComponentLoader.forClassLoader(EarlyInstrumentationConfig.class.getClassLoader());
  }

  private static final class EnvironmentConfigProperties implements ConfigProperties {
    private final ConfigurableEnvironment environment;

    private EnvironmentConfigProperties(ConfigurableEnvironment environment) {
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
      List<String> values = readList(environment, name, String.class);
      return values == null ? emptyList() : values;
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
