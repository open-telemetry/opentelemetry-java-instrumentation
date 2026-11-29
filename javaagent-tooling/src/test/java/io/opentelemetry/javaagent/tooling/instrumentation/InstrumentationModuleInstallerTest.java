/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.instrumentation;

import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.javaagent.extension.instrumentation.internal.AgentDistributionConfig;
import io.opentelemetry.sdk.autoconfigure.spi.ConfigProperties;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class InstrumentationModuleInstallerTest {

  @BeforeEach
  @AfterEach
  void tearDown() {
    AgentDistributionConfig.resetForTest();
  }

  @ParameterizedTest(
      name =
          "isInstrumentationEnabled(firstEnabled={0}, secondEnabled={1}, defaultEnabled={2}) = {3}")
  @MethodSource("instrumentationEnabledParams")
  void testIsInstrumentationEnabled(
      Boolean firstEnabled,
      Boolean secondEnabled,
      boolean defaultEnabled,
      boolean expected) {

    ConfigProperties config = mock(ConfigProperties.class);
    when(config.getBoolean("otel.instrumentation.first.enabled")).thenReturn(firstEnabled);
    when(config.getBoolean("otel.instrumentation.second.enabled")).thenReturn(secondEnabled);
    when(config.getBoolean("otel.instrumentation.common.default-enabled", true))
        .thenReturn(defaultEnabled);
    when(config.getBoolean("otel.javaagent.experimental.force-synchronous-agent-listeners", false))
        .thenReturn(false);
    when(config.getList("otel.javaagent.exclude-classes")).thenReturn(emptyList());
    when(config.getList("otel.javaagent.exclude-class-loaders")).thenReturn(emptyList());

    AgentDistributionConfig distributionConfig =
        AgentDistributionConfig.fromConfigProperties(config);
    AgentDistributionConfig.set(distributionConfig);

    assertThat(
            AgentDistributionConfig.get()
                .isInstrumentationEnabled(asList("first", "second"), defaultEnabled))
        .isEqualTo(expected);
  }

  private static Stream<Arguments> instrumentationEnabledParams() {
    return Stream.of(
        Arguments.of(false, false, true, false),
        Arguments.of(true, null, true, true),
        Arguments.of(null, true, true, true),
        Arguments.of(true, true, true, true),
        Arguments.of(false, true, true, false),
        Arguments.of(true, false, true, true),
        Arguments.of(null, null, true, true),
        Arguments.of(false, false, false, false),
        Arguments.of(true, null, false, true),
        Arguments.of(null, true, false, true),
        Arguments.of(true, true, false, true),
        Arguments.of(false, true, false, false),
        Arguments.of(true, false, false, true),
        Arguments.of(null, null, false, false));
  }
}
