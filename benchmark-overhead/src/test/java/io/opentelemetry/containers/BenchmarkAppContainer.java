/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.containers;

import io.opentelemetry.agents.Agent;
import io.opentelemetry.agents.AgentResolver;
import io.opentelemetry.config.LoadScenario;
import io.opentelemetry.util.NamingConventions;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startable;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

public final class BenchmarkAppContainer {

  public static final String IMAGE =
      "ghcr.io/open-telemetry/opentelemetry-java-instrumentation/"
          + "petclinic-rest-base@sha256:c33578f9be13bb3ba31cd5f46fb308b71363f9913622fc928998c407767bb2d7";
  private static final Logger logger = LoggerFactory.getLogger(BenchmarkAppContainer.class);
  private final AgentResolver agentResolver = new AgentResolver();

  private final Network network;
  private final Startable collector;
  private final Agent agent;
  private final NamingConventions namingConventions;
  private final String serviceName;
  private final String resultsDirectory;

  public BenchmarkAppContainer(
      Network network,
      Startable collector,
      Agent agent,
      NamingConventions namingConventions,
      String serviceName,
      String resultsDirectory) {
    this.network = network;
    this.collector = collector;
    this.agent = agent;
    this.namingConventions = namingConventions;
    this.serviceName = serviceName;
    this.resultsDirectory = resultsDirectory;
  }

  public GenericContainer<?> build(
      LoadScenario.App app, Map<String, String> jvmProperties, Map<String, String> variantEnv)
      throws Exception {
    Optional<Path> agentJar = agentResolver.resolve(agent);

    GenericContainer<?> container =
        new GenericContainer<>(DockerImageName.parse(app.image() == null ? IMAGE : app.image()))
            .withNetwork(network)
            .withNetworkAliases(app.id())
            .withLogConsumer(new Slf4jLogConsumer(logger))
            .withExposedPorts(app.port())
            .withFileSystemBind(resultsDirectory, namingConventions.containerResults())
            .withCopyFileToContainer(
                MountableFile.forClasspathResource("overhead.jfc"), "/app/overhead.jfc")
            .waitingFor(Wait.forHttp(app.ready()).forPort(app.port()))
            .dependsOn(collector)
            .withEnv(app.env())
            .withEnv(variantEnv)
            .withCommand(buildCommandline(app.jar(), agentJar, jvmProperties));

    if (app.builtJar() != null) {
      container.withCopyFileToContainer(
          MountableFile.forHostPath(app.builtJar()), "/app/" + app.jar());
    }
    agentJar.ifPresent(agentPath ->
        container.withCopyFileToContainer(
            MountableFile.forHostPath(agentPath), "/app/" + agentPath.getFileName().toString()));
    return container;
  }

  @NotNull
  private String[] buildCommandline(
      String jarName, Optional<Path> agentJar, Map<String, String> jvmProperties) {
    List<String> result =
        new ArrayList<>(
            Arrays.asList(
                "java",
                "-Dotel.traces.exporter=otlp",
                "-Dotel.imr.export.interval=5000",
                "-Dotel.exporter.otlp.insecure=true",
                "-Dotel.exporter.otlp.endpoint=http://collector:4318",
                "-Dotel.resource.attributes=service.name=" + serviceName));
    jvmProperties.forEach((key, value) -> result.add("-D" + key + "=" + value));
    agentJar.ifPresent(path -> result.add("-javaagent:/app/" + path.getFileName()));

    result.add("-jar");
    result.add("/app/" + jarName);
    return result.toArray(new String[] {});
  }
}
