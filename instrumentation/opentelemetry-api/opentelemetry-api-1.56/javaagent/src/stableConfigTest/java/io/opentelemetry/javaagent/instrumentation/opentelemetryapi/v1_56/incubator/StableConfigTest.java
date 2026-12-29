/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_56.incubator;

import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.config.DeclarativeConfigProperties;
import io.opentelemetry.api.incubator.ExtendedOpenTelemetry;
import io.opentelemetry.api.incubator.config.ConfigProvider;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class StableConfigTest {
  @RegisterExtension
  static final AgentInstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void structuredDefaults() {
    ConfigProvider provider =
        ((ExtendedOpenTelemetry) GlobalOpenTelemetry.get()).getConfigProvider();
    DeclarativeConfigProperties foo =
        provider.getInstrumentationConfig().getStructured("java").getStructured("foo");
    assertThat(provider.getInstrumentationConfig("foo").getString("bar")).isEqualTo("baz");
    assertThat(provider.getGeneralInstrumentationConfig().getPropertyKeys()).isEmpty();
    DeclarativeConfigProperties defaultProperties = DeclarativeConfigProperties.empty();
    List<DeclarativeConfigProperties> defaultList = singletonList(defaultProperties);

    assertThat(foo.getStructuredList("missing")).isNull();
    assertThat(foo.getStructured("missing", defaultProperties)).isSameAs(defaultProperties);
    assertThat(foo.getStructuredList("missing", defaultList)).isSameAs(defaultList);
    assertThat(foo.getStructured("child", defaultProperties).getString("nested"))
        .isEqualTo("value");
    assertThat(foo.getStructuredList("entries"))
        .singleElement()
        .satisfies(entry -> assertThat(entry.getString("nested")).isEqualTo("value"));
    assertThat(foo.getStructuredList("entries", defaultList))
        .singleElement()
        .satisfies(entry -> assertThat(entry.getString("nested")).isEqualTo("value"));
  }
}
