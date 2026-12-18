/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling;

import io.opentelemetry.common.ComponentLoader;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.internal.DeclarativeConfigProviderLoader;
import io.opentelemetry.sdk.autoconfigure.spi.internal.DeclarativeConfigurationMapper;
import io.opentelemetry.sdk.autoconfigure.spi.internal.DeclarativeConfigurationYamlParser;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nullable;

// SDK 1.69.0 looks up the YAML parser and model mapper using the API's class loader.
// In the agent, the API is bootstrap-loaded, so that lookup cannot see the bundled providers.
// Remove this workaround once the agent uses an SDK release containing the fix:
// https://github.com/open-telemetry/opentelemetry-java/pull/9134
final class DeclarativeConfigProviderShim {

  static void install() {
    try {
      Method resolve =
          DeclarativeConfigProviderLoader.class.getDeclaredMethod(
              "resolveProvider",
              AtomicReference.class,
              Class.class,
              ComponentLoader.class,
              String.class);
      resolve.setAccessible(true);
      ComponentLoader loader =
          ComponentLoader.forClassLoader(DeclarativeConfigProviderLoader.class.getClassLoader());
      install(
          "MAPPER",
          new LazyMapper(
              new Resolver<>(
                  resolve,
                  loader,
                  DeclarativeConfigurationMapper.class,
                  "No DeclarativeConfigurationMapper provider is available. Add the optional "
                      + "opentelemetry-sdk-extension-declarative-config-jackson2 artifact or register a "
                      + "custom mapper provider.")));
      install(
          "YAML_PARSER",
          new LazyParser(
              new Resolver<>(
                  resolve,
                  loader,
                  DeclarativeConfigurationYamlParser.class,
                  "No DeclarativeConfigurationYamlParser provider is available. Add the optional "
                      + "opentelemetry-sdk-extension-declarative-config-snakeyaml-engine2 artifact or register a "
                      + "custom parser provider.")));
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Unable to install declarative configuration shim", e);
    }
  }

  // The field and delegate are paired with the corresponding SDK provider type above.
  @SuppressWarnings("unchecked")
  private static <T> void install(String fieldName, T delegate)
      throws ReflectiveOperationException {
    Field field = DeclarativeConfigProviderLoader.class.getDeclaredField(fieldName);
    field.setAccessible(true);
    ((AtomicReference<T>) field.get(null)).compareAndSet(null, delegate);
  }

  private static final class Resolver<T> {
    private final AtomicReference<T> resolved = new AtomicReference<>();
    private final Method resolve;
    private final ComponentLoader loader;
    private final Class<T> type;
    private final String errorMessage;

    private Resolver(Method resolve, ComponentLoader loader, Class<T> type, String errorMessage) {
      this.resolve = resolve;
      this.loader = loader;
      this.type = type;
      this.errorMessage = errorMessage;
    }

    private T get() {
      T provider = resolved.get();
      if (provider != null) {
        return provider;
      }
      try {
        return type.cast(resolve.invoke(null, resolved, type, loader, errorMessage));
      } catch (InvocationTargetException e) {
        Throwable cause = e.getCause();
        if (cause instanceof RuntimeException) {
          throw (RuntimeException) cause;
        }
        if (cause instanceof Error) {
          throw (Error) cause;
        }
        throw new IllegalStateException(cause);
      } catch (IllegalAccessException e) {
        throw new IllegalStateException("Unable to resolve declarative configuration provider", e);
      }
    }
  }

  private static final class LazyMapper implements DeclarativeConfigurationMapper {
    private final Resolver<DeclarativeConfigurationMapper> resolver;

    private LazyMapper(Resolver<DeclarativeConfigurationMapper> resolver) {
      this.resolver = resolver;
    }

    @Override
    public <T> T convert(Object value, Class<T> targetType) {
      return resolver.get().convert(value, targetType);
    }

    @Override
    @Nullable
    public Map<String, Object> toMap(Object value) {
      return resolver.get().toMap(value);
    }
  }

  private static final class LazyParser implements DeclarativeConfigurationYamlParser {
    private final Resolver<DeclarativeConfigurationYamlParser> resolver;

    private LazyParser(Resolver<DeclarativeConfigurationYamlParser> resolver) {
      this.resolver = resolver;
    }

    @Override
    public Object parse(
        InputStream input,
        Map<String, String> environmentVariables,
        Map<Object, Object> systemProperties) {
      return resolver.get().parse(input, environmentVariables, systemProperties);
    }
  }

  private DeclarativeConfigProviderShim() {}
}
