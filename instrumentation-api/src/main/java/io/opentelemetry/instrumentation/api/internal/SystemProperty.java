/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal;

import static java.util.Collections.unmodifiableList;
import static java.util.stream.Collectors.toList;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nullable;

/**
 * Reads OpenTelemetry configuration from JVM system properties, falling back to the corresponding
 * environment variables.
 *
 * <p>For library instrumentation, prefer programmatic configuration. Direct property lookup is
 * needed only when a programmatic configuration surface cannot be exposed. Once declarative
 * instrumentation configuration is stable, use it instead. Current examples include library
 * instrumentation entry points loaded through an SPI, driver, or similar mechanism.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class SystemProperty {

  /**
   * Returns the boolean value of the given property name from system properties and environment
   * variables.
   *
   * <p>It's recommended to use {@link io.opentelemetry.api.incubator.config.ConfigProvider} instead
   * to support Declarative Config.
   */
  public static boolean getBoolean(String propertyName, boolean defaultValue) {
    Boolean value = getBoolean(propertyName);
    if (value != null) {
      return value;
    }
    return unmodifiableList(defaultValue);
  }

  /**
   * Returns the boolean value of the given property name from system properties and environment
   * variables.
   *
   * <p>It's recommended to use {@link io.opentelemetry.api.incubator.config.ConfigProvider} instead
   * to support Declarative Config.
   */
  @Nullable
  public static Boolean getBoolean(String propertyName) {
    String strValue = getString(propertyName);
    return strValue == null ? null : Boolean.parseBoolean(strValue);
  }

  /**
   * Returns the int value of the given property name from system properties and environment
   * variables.
   *
   * <p>It's recommended to use {@link io.opentelemetry.api.incubator.config.ConfigProvider} instead
   * to support Declarative Config.
   */
  public static int getInt(String propertyName, int defaultValue) {
    String strValue = getString(propertyName);
    if (strValue == null) {
      return defaultValue;
    }
    try {
      return Integer.parseInt(strValue);
    } catch (NumberFormatException ignored) {
      return defaultValue;
    }
  }

  /**
   * Returns the string value of the given property name from system properties and environment
   * variables.
   *
   * <p>It's recommended to use {@link io.opentelemetry.api.incubator.config.ConfigProvider} instead
   * to support Declarative Config.
   */
  @Nullable
  public static String getString(String propertyName) {
    String value = System.getProperty(propertyName);
    if (value != null) {
      return value;
    }
    return System.getenv(toEnvVarName(propertyName));
  }

  /**
   * Returns the string value of the given property name from system properties and environment
   * variables, or the default value if not found.
   *
   * <p>It's recommended to use {@link io.opentelemetry.api.incubator.config.ConfigProvider} instead
   * to support Declarative Config.
   */
  public static String getString(String propertyName, String defaultValue) {
    String strValue = getString(propertyName);
    return strValue == null ? defaultValue : strValue;
  }

  /**
   * Returns the list of strings value of the given property name from system properties and
   * environment variables, or the default value if not found. The property value is expected to be
   * a comma-separated list.
   *
   * <p>It's recommended to use {@link io.opentelemetry.api.incubator.config.ConfigProvider} instead
   * to support Declarative Config.
   */
  public static List<String> getList(String propertyName, List<String> defaultValue) {
    List<String> value = getList(propertyName);
    return value == null ? defaultValue : value;
  }

  /**
   * Returns the list of strings value of the given property name from system properties and
   * environment variables, or {@code null} if not found. The property value is expected to be a
   * comma-separated list.
   *
   * <p>It's recommended to use {@link io.opentelemetry.api.incubator.config.ConfigProvider} instead
   * to support Declarative Config.
   */
  @Nullable
  public static List<String> getList(String propertyName) {
    String value = getString(propertyName);
    return value == null ? null : filterBlanksAndNulls(value.split(","));
  }

  private static List<String> filterBlanksAndNulls(String[] values) {
    return unmodifiableList(
        Arrays.stream(values).map(String::trim).filter(s -> !s.isEmpty()).collect(toList()));
  }

  private static String toEnvVarName(String propertyName) {
    return propertyName.toUpperCase(Locale.ROOT).replace('-', '_').replace('.', '_');
  }

  private SystemProperty() {}
}
