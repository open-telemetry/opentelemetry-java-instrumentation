/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.config;

import io.opentelemetry.agents.Agent;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

/** Defines all test configurations */
public enum Configs {
  RELEASE(
      petclinic()
          .name("release")
          .description("compares no agent, latest stable, and latest snapshot agents")
          .withAgents(Agent.NONE, Agent.LATEST_RELEASE, Agent.LATEST_SNAPSHOT)
          .build());

  public final TestConfig config;

  public static Stream<TestConfig> all() {
    return Arrays.stream(Configs.values()).map(x -> x.config);
  }

  public static TestConfig manualPetclinic(Path agentDir) {
    return petclinic()
        .name("petclinic")
        .description("compares no agent, latest release, and dispatched revision")
        .withAgents(Agent.NONE, latestRelease(agentDir), revision(agentDir, "revision"))
        .build();
  }

  public static Stream<TestConfig> manualWebFlux(Path agentDir) {
    return Stream.of(
        TestConfig.builder()
            .name("standard")
            .warmupSeconds(60)
            .withWebFlux(Agent.NONE, false, false)
            .withWebFlux(latestRelease(agentDir), true, false)
            .withWebFlux(revision(agentDir, "revision"), true, false)
            .build(),
        TestConfig.builder()
            .name("reactor")
            .warmupSeconds(60)
            .withWebFlux(revision(agentDir, "reactor-off-auto-off"), false, false)
            .withWebFlux(revision(agentDir, "reactor-on-auto-off"), true, false)
            .withWebFlux(revision(agentDir, "reactor-off-auto-on"), false, true)
            .withWebFlux(revision(agentDir, "reactor-on-auto-on"), true, true)
            .build());
  }

  public static Stream<TestConfig> manualWebFluxDiagnostics(Path agentDir) {
    var cases =
        List.of(
            new Diagnostic("off-off", false, false, "baseline"),
            new Diagnostic("on-off", true, false, "baseline"),
            new Diagnostic("off-on", false, true, "baseline"),
            new Diagnostic("on-on", true, true, "baseline"),
            new Diagnostic("pass-through-on", true, true, "pass-through"),
            new Diagnostic("no-agent-scheduler", true, true, "no-agent-scheduler"),
            new Diagnostic("no-observation", true, true, "no-observation"),
            new Diagnostic("transparent-lift", true, true, "transparent-lift"),
            new Diagnostic("compact-scopes", true, true, "compact-scopes"),
            new Diagnostic("pass-through-off", true, false, "pass-through"));
    return Stream.of(
        diagnosticBlock(agentDir, "diagnostic-1", cases),
        diagnosticBlock(agentDir, "diagnostic-2", cases.reversed()));
  }

  private static TestConfig diagnosticBlock(Path agentDir, String block, List<Diagnostic> cases) {
    var config = TestConfig.builder().name(block).warmupSeconds(45).webFluxSeconds(60);
    for (var variant : cases) {
      config.withWebFlux(
          revision(agentDir, variant.name()),
          variant.reactor(),
          variant.automatic(),
          variant.mode());
    }
    return config.build();
  }

  private record Diagnostic(String name, boolean reactor, boolean automatic, String mode) {}

  private static Agent latestRelease(Path agentDir) {
    return new Agent(
        "latest", "latest release", agentDir.resolve("release-agent.jar").toUri().toString());
  }

  private static Agent revision(Path agentDir, String name) {
    return new Agent(
        name, "dispatched revision", agentDir.resolve("revision-agent.jar").toUri().toString());
  }

  private static TestConfig.Builder petclinic() {
    return TestConfig.builder().warmupSeconds(60);
  }

  Configs(TestConfig config) {
    this.config = config;
  }
}
