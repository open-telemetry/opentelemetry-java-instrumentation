/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.extension.instrumentation.internal;

import static java.util.Collections.emptyMap;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.sdk.autoconfigure.spi.internal.DefaultConfigProperties;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AgentDistributionConfigTest {

  @Test
  void flatConfigDefaults() {
    AgentDistributionConfig config =
        AgentDistributionConfig.fromConfigProperties(
            DefaultConfigProperties.createFromMap(emptyMap()));

    assertThat(config.isForceSynchronousAgentListeners()).isFalse();
    assertThat(config.getExcludeClasses()).isEmpty();
    assertThat(config.getExcludeClassLoaders()).isEmpty();
    assertThat(config.isThreadDetailsEnabled()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void flatConfig(boolean enabled) {
    Map<String, String> properties = new HashMap<>();
    properties.put(
        "otel.javaagent.experimental.force-synchronous-agent-listeners", Boolean.toString(enabled));
    properties.put("otel.javaagent.exclude-classes", "example.First, example.Second*");
    properties.put("otel.javaagent.exclude-class-loaders", "example.Loader, example.OtherLoader");
    properties.put("otel.javaagent.capture-thread-attributes", Boolean.toString(enabled));

    AgentDistributionConfig config =
        AgentDistributionConfig.fromConfigProperties(
            DefaultConfigProperties.createFromMap(properties));

    assertThat(config.isForceSynchronousAgentListeners()).isEqualTo(enabled);
    assertThat(config.getExcludeClasses()).containsExactly("example.First", "example.Second*");
    assertThat(config.getExcludeClassLoaders())
        .containsExactly("example.Loader", "example.OtherLoader");
    assertThat(config.isThreadDetailsEnabled()).isEqualTo(enabled);
  }
}
