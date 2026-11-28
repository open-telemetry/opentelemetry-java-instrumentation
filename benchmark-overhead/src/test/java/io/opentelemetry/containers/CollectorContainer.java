/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.containers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

public class CollectorContainer {

  static final int COLLECTOR_PORT = 4317;
  static final int COLLECTOR_HEALTH_CHECK_PORT = 13133;
  private static final String DIAGNOSTIC_IMAGE =
      "otel/opentelemetry-collector-contrib@sha256:3e18fe04181de50bdd72e23ad4a4d6214b54351e63d496f1c58127cc4541ad7f";

  private static final Logger logger = LoggerFactory.getLogger(CollectorContainer.class);

  public static GenericContainer<?> build(Network network) {

    String image =
        "webflux-reactor-diagnostics".equals(System.getProperty("load.benchmark.workload"))
            ? DIAGNOSTIC_IMAGE
            : "otel/opentelemetry-collector-contrib:latest";
    return new GenericContainer<>(DockerImageName.parse(image))
        .withNetwork(network)
        .withNetworkAliases("collector")
        .withLogConsumer(new Slf4jLogConsumer(logger))
        .withExposedPorts(COLLECTOR_PORT, COLLECTOR_HEALTH_CHECK_PORT)
        .waitingFor(Wait.forHttp("/health").forPort(COLLECTOR_HEALTH_CHECK_PORT))
        .withCopyFileToContainer(
            MountableFile.forClasspathResource("collector.yaml"), "/etc/otel.yaml")
        .withCommand("--config /etc/otel.yaml");
  }
}
