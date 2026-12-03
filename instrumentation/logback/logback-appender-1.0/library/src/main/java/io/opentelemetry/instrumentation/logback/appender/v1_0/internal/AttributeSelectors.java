/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.logback.appender.v1_0.internal;

import static java.util.Collections.emptyList;
import static java.util.stream.Collectors.toList;

import java.util.Arrays;
import java.util.List;
import javax.annotation.Nullable;

/**
 * Factories for the attribute key selectors used by the OpenTelemetry Logback appender.
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
public final class AttributeSelectors {

  /** Splits a comma-separated configuration value, dropping blank entries. */
  public static List<String> split(@Nullable String value) {
    if (value == null) {
      return emptyList();
    }
    return Arrays.stream(value.split(","))
        .map(String::trim)
        .filter(entry -> !entry.isEmpty())
        .collect(toList());
  }

  private AttributeSelectors() {}
}
