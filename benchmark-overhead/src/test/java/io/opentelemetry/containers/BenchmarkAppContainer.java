/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.containers;

import io.opentelemetry.agents.Agent;
import io.opentelemetry.agents.AgentResolver;
import io.opentelemetry.util.NamingConventions;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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
  private static final int PETCLINIC_PORT = 9966;
  private final AgentResolver agentResolver = new AgentResolver();

  private final Network network;
  private final Startable collector;
  private final Agent agent;
  private final NamingConventions namingConventions;
  private final String serviceName;

  public BenchmarkAppContainer(
      Network network,
      Startable collector,
      Agent agent,
      NamingConventions namingConventions,
      String serviceName) {
    this.network = network;
    this.collector = collector;
    this.agent = agent;
    this.namingConventions = namingConventions;
    this.serviceName = serviceName;
  }

  public GenericContainer<?> buildPetclinic() throws Exception {
    return build(
            "petclinic", PETCLINIC_PORT, "/petclinic/actuator/health", "spring-petclinic-rest.jar")
        .withEnv("spring_profiles_active", "postgres,spring-data-jpa")
        .withEnv("spring_sql_init_mode", "never")
        .withEnv(
            "spring_datasource_url",
            "jdbc:postgresql://postgres:5432/" + PostgresContainer.DATABASE_NAME)
        .withEnv("spring_datasource_username", PostgresContainer.USERNAME)
        .withEnv("spring_datasource_password", PostgresContainer.PASSWORD)
        .withEnv("spring_jpa_hibernate_ddl-auto", "none");
  }

  public GenericContainer<?> buildWebFlux(Path appJar) throws Exception {
    String jarName = "webflux-benchmark.jar";
    return build("webflux", 8080, "/owners/1", jarName)
        .withCopyFileToContainer(MountableFile.forHostPath(appJar), "/app/" + jarName)
        .withEnv(
            "SPRING_R2DBC_URL",
            "r2dbc:postgresql://postgres:5432/" + PostgresContainer.DATABASE_NAME)
        .withEnv("SPRING_R2DBC_USERNAME", PostgresContainer.USERNAME)
        .withEnv("SPRING_R2DBC_PASSWORD", PostgresContainer.PASSWORD);
  }

  private GenericContainer<?> build(String workload, int port, String readyPath, String jarName)
      throws Exception {
    Optional<Path> agentJar = agentResolver.resolve(agent);

    // Both apps use the same JVM and image entrypoint.
    GenericContainer<?> container =
        new GenericContainer<>(DockerImageName.parse(IMAGE))
            .withNetwork(network)
            .withNetworkAliases(workload)
            .withLogConsumer(new Slf4jLogConsumer(logger))
            .withExposedPorts(port)
            .withFileSystemBind(
                namingConventions.localResults(), namingConventions.containerResults())
            .withCopyFileToContainer(
                MountableFile.forClasspathResource("overhead.jfc"), "/app/overhead.jfc")
            .waitingFor(Wait.forHttp(readyPath).forPort(port))
            .dependsOn(collector)
            .withCommand(buildCommandline(jarName, agentJar));

    agentJar.ifPresent(agentPath ->
        container.withCopyFileToContainer(
            MountableFile.forHostPath(agentPath), "/app/" + agentPath.getFileName().toString()));
    return container;
  }

  @NotNull
  private String[] buildCommandline(String jarName, Optional<Path> agentJar) {
    List<String> result =
        new ArrayList<>(
            Arrays.asList(
                "java",
                "-Dotel.traces.exporter=otlp",
                "-Dotel.imr.export.interval=5000",
                "-Dotel.exporter.otlp.insecure=true",
                "-Dotel.exporter.otlp.endpoint=http://collector:4318",
                "-Dotel.resource.attributes=service.name=" + serviceName));
    agentJar.ifPresent(path -> result.add("-javaagent:/app/" + path.getFileName()));

    result.add("-jar");
    result.add("/app/" + jarName);
    return result.toArray(new String[] {});
  }
}
