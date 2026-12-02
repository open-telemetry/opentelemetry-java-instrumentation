/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure.internal.instrumentation.logging;

import static java.util.Collections.emptyList;

import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import java.util.List;

final class StructuredAttributesConfig {

  static IncludeExclude getSelector(DeclarativeConfigProperties config) {
    DeclarativeConfigProperties selector =
        config.get("java").get("common").get("logging").get("structured_attributes");
    List<String> included = selector.getScalarList("included", String.class);
    List<String> excluded = selector.getScalarList("excluded", String.class);
    return IncludeExclude.builder()
        .setIncluded(included == null ? emptyList() : included)
        .setExcluded(excluded == null ? emptyList() : excluded)
        .build();
  }

  private StructuredAttributesConfig() {}
}
