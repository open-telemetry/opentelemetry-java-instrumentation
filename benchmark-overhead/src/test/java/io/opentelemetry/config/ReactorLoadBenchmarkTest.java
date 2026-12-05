/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.opentelemetry.agents.Agent;
import io.opentelemetry.config.LoadBenchmark.AgentSelection;
import io.opentelemetry.config.LoadBenchmark.Variant;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReactorLoadBenchmarkTest {

  @Test
  void pairsEachAutomaticPropagationSettingWithAnUnattachedControl(@TempDir Path agentDirectory) {
    var variants = LoadBenchmark.get("webflux-reactor").variants();
    assertThat(variants)
        .extracting(
            Variant::name,
            Variant::agent,
            variant -> variant.jvmProperties().get("benchmark.reactor.automatic"),
            variant -> variant.jvmProperties().get("otel.instrumentation.reactor.enabled"))
        .containsExactly(
            tuple("no-agent-automatic-off", AgentSelection.NONE, "false", null),
            tuple("reactor-off-automatic-off", AgentSelection.REVISION, "false", "false"),
            tuple("reactor-on-automatic-off", AgentSelection.REVISION, "false", "true"),
            tuple("no-agent-automatic-on", AgentSelection.NONE, "true", null),
            tuple("reactor-off-automatic-on", AgentSelection.REVISION, "true", "false"),
            tuple("reactor-on-automatic-on", AgentSelection.REVISION, "true", "true"));
    assertThat(variants)
        .filteredOn(variant -> variant.agent() == AgentSelection.NONE)
        .allSatisfy(
            variant -> assertThat(variant.resolveAgent(agentDirectory)).isSameAs(Agent.NONE));
  }
}
