/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.config.bridge;

import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.common.ComponentLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;

@SuppressWarnings("deprecation") // adapts the retained 2.x type to the SDK 1.69 API
final class DeclarativeConfigPropertiesAdapters {

  static io.opentelemetry.api.config.DeclarativeConfigProperties toStable(
      DeclarativeConfigProperties properties) {
    return new IncubatorToStable(properties);
  }

  @Nullable
  static DeclarativeConfigProperties toIncubator(
      @Nullable io.opentelemetry.api.config.DeclarativeConfigProperties properties) {
    return properties == null ? null : new StableToIncubator(properties);
  }

  private static final class IncubatorToStable
      implements io.opentelemetry.api.config.DeclarativeConfigProperties {
    private final DeclarativeConfigProperties delegate;

    private IncubatorToStable(DeclarativeConfigProperties delegate) {
      this.delegate = delegate;
    }

    @Nullable
    @Override
    public String getString(String name) {
      return delegate.getString(name);
    }

    @Nullable
    @Override
    public Boolean getBoolean(String name) {
      return delegate.getBoolean(name);
    }

    @Nullable
    @Override
    public Integer getInt(String name) {
      return delegate.getInt(name);
    }

    @Nullable
    @Override
    public Long getLong(String name) {
      return delegate.getLong(name);
    }

    @Nullable
    @Override
    public Double getDouble(String name) {
      return delegate.getDouble(name);
    }

    @Nullable
    @Override
    public <T> List<T> getScalarList(String name, Class<T> scalarType) {
      return delegate.getScalarList(name, scalarType);
    }

    @Override
    public boolean isString(String name) {
      return delegate.isString(name);
    }

    @Override
    public boolean isBoolean(String name) {
      return delegate.isBoolean(name);
    }

    @Override
    public boolean isInt(String name) {
      return delegate.isInt(name);
    }

    @Override
    public boolean isLong(String name) {
      return delegate.isLong(name);
    }

    @Override
    public boolean isDouble(String name) {
      return delegate.isDouble(name);
    }

    @Nullable
    @Override
    public io.opentelemetry.api.config.DeclarativeConfigProperties getStructured(String name) {
      DeclarativeConfigProperties child = delegate.getStructured(name);
      return child == null ? null : new IncubatorToStable(child);
    }

    @Nullable
    @Override
    public List<io.opentelemetry.api.config.DeclarativeConfigProperties> getStructuredList(
        String name) {
      List<DeclarativeConfigProperties> children = delegate.getStructuredList(name);
      if (children == null) {
        return null;
      }
      List<io.opentelemetry.api.config.DeclarativeConfigProperties> result =
          new ArrayList<>(children.size());
      for (DeclarativeConfigProperties child : children) {
        result.add(new IncubatorToStable(child));
      }
      return result;
    }

    @Override
    public Set<String> getPropertyKeys() {
      return delegate.getPropertyKeys();
    }

    @Override
    public ComponentLoader getComponentLoader() {
      return delegate.getComponentLoader();
    }
  }

  private static final class StableToIncubator implements DeclarativeConfigProperties {
    private final io.opentelemetry.api.config.DeclarativeConfigProperties delegate;

    private StableToIncubator(
        io.opentelemetry.api.config.DeclarativeConfigProperties delegate) {
      this.delegate = delegate;
    }

    @Nullable
    @Override
    public String getString(String name) {
      return delegate.getString(name);
    }

    @Nullable
    @Override
    public Boolean getBoolean(String name) {
      return delegate.getBoolean(name);
    }

    @Nullable
    @Override
    public Integer getInt(String name) {
      return delegate.getInt(name);
    }

    @Nullable
    @Override
    public Long getLong(String name) {
      return delegate.getLong(name);
    }

    @Nullable
    @Override
    public Double getDouble(String name) {
      return delegate.getDouble(name);
    }

    @Nullable
    @Override
    public <T> List<T> getScalarList(String name, Class<T> scalarType) {
      return delegate.getScalarList(name, scalarType);
    }

    @Override
    public boolean isString(String name) {
      return delegate.isString(name);
    }

    @Override
    public boolean isBoolean(String name) {
      return delegate.isBoolean(name);
    }

    @Override
    public boolean isInt(String name) {
      return delegate.isInt(name);
    }

    @Override
    public boolean isLong(String name) {
      return delegate.isLong(name);
    }

    @Override
    public boolean isDouble(String name) {
      return delegate.isDouble(name);
    }

    @Nullable
    @Override
    public DeclarativeConfigProperties getStructured(String name) {
      io.opentelemetry.api.config.DeclarativeConfigProperties child =
          delegate.getStructured(name);
      return child == null ? null : new StableToIncubator(child);
    }

    @Nullable
    @Override
    public List<DeclarativeConfigProperties> getStructuredList(String name) {
      List<io.opentelemetry.api.config.DeclarativeConfigProperties> children =
          delegate.getStructuredList(name);
      if (children == null) {
        return null;
      }
      List<DeclarativeConfigProperties> result = new ArrayList<>(children.size());
      for (io.opentelemetry.api.config.DeclarativeConfigProperties child : children) {
        result.add(new StableToIncubator(child));
      }
      return result;
    }

    @Override
    public Set<String> getPropertyKeys() {
      return delegate.getPropertyKeys();
    }

    @Override
    public ComponentLoader getComponentLoader() {
      return delegate.getComponentLoader();
    }
  }

  private DeclarativeConfigPropertiesAdapters() {}
}
