/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ConfigsTest {
  @TempDir Path directory;

  @Test
  void comparisonRequiresBothAgentJars() throws Exception {
    assertThatThrownBy(() -> Configs.petclinicComparison(""))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Configs.petclinicComparison(directory.toString()))
        .hasMessageContaining("release-agent.jar");
    Files.createFile(directory.resolve("release-agent.jar"));
    assertThatThrownBy(() -> Configs.petclinicComparison(directory.toString()))
        .hasMessageContaining("revision-agent.jar");
    Files.createFile(directory.resolve("revision-agent.jar"));

    TestConfig config = Configs.petclinicComparison(directory.toString());
    assertThat(config.getAgents()).extracting("name").containsExactly("none", "latest", "revision");
    assertThat(config.getTotalIterations()).isEqualTo(5000);
    assertThat(config.getConcurrentConnections()).isEqualTo(5);
    assertThat(config.getWarmupSeconds()).isEqualTo(60);
    assertThat(config.getMaxRequestRate()).isZero();
  }
}
