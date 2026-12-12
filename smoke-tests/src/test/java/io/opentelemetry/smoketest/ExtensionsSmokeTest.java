/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.smoketest;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.Arrays.asList;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.output.OutputFrame;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

@DisabledIf("io.opentelemetry.smoketest.TestContainerManager#useWindowsContainers")
class ExtensionsSmokeTest {

  private static final Logger logger = LoggerFactory.getLogger(ExtensionsSmokeTest.class);

  private static final String TARGET_AGENT_FILENAME = "/opentelemetry-javaagent.jar";
  private static final String AGENT_PATH =
      System.getProperty("io.opentelemetry.smoketest.agent.shadowJar.path");

  private static final String TARGET_EXTENSION_FILENAME = "/opentelemetry-extension.jar";
  private static final String EXTENSION_INLINE_PATH =
      System.getProperty("io.opentelemetry.smoketest.extension.path");

  private static final String TARGET_APP_FILENAME = "/app.jar";
  private static final String APP_PATH =
      System.getProperty("io.opentelemetry.smoketest.extension.testapp.path");

  private static final String IMAGE =
      "eclipse-temurin:21@sha256:c861c938f5ca89b5f2c22ac53d1dc270a1b029bace4fbccb6aa7966d569656d0";

  @Test
  void inlinedExtension() throws InterruptedException {
    runInlinedExtension("");
  }

  @Test
  void inlinedExtensionWithDeclarativeConfiguration() throws InterruptedException {
    runInlinedExtension("yaml");
  }

  @Test
  void inlinedExtensionWithDeclarativeModel() throws InterruptedException {
    runInlinedExtension("model");
  }

  private static void runInlinedExtension(String declarative) throws InterruptedException {
    List<String> cmd = new ArrayList<>();
    cmd.add("java");
    cmd.add("-verbose:class");
    cmd.add("-javaagent:" + TARGET_AGENT_FILENAME);

    Map<String, String> config = new HashMap<>();
    // disable export as we only instrument
    config.put("otel.logs.exporter", "none");
    config.put("otel.metrics.exporter", "none");
    config.put("otel.traces.exporter", "none");
    // add extension
    config.put("otel.javaagent.extensions", TARGET_EXTENSION_FILENAME);
    // toggle debug if needed
    config.put("otel.javaagent.debug", "false");
    if (!declarative.isEmpty()) {
      config.put("otel.smoketest.declarative", declarative);
      config.put("otel.instrumentation.common.default-enabled", "false");
    }
    config.forEach((k, v) -> cmd.add(String.format("-D%s=%s", k, v)));

    cmd.add("-jar");
    cmd.add(TARGET_APP_FILENAME);

    Slf4jLogConsumer logConsumer = new Slf4jLogConsumer(logger);
    GenericContainer<?> target =
        new GenericContainer<>(DockerImageName.parse(IMAGE))
            .withStartupTimeout(Duration.ofMinutes(1))
            .withLogConsumer(frame -> {
              if (!frame.getUtf8String().contains("[class,load]")) {
                logConsumer.accept(frame);
              }
            })
            .withCopyFileToContainer(MountableFile.forHostPath(AGENT_PATH), TARGET_AGENT_FILENAME)
            .withCopyFileToContainer(
                MountableFile.forHostPath(EXTENSION_INLINE_PATH), TARGET_EXTENSION_FILENAME)
            .withCopyFileToContainer(MountableFile.forHostPath(APP_PATH), TARGET_APP_FILENAME)
            .withCommand(String.join(" ", cmd));

    logger.info("starting JVM with command: " + String.join(" ", cmd));
    target.start();
    while (target.isRunning()) {
      Thread.sleep(100);
    }

    String output = target.getLogs(OutputFrame.OutputType.STDOUT);
    List<String> appOutput = asList(output.split("\n"));
    assertThat(appOutput)
        .describedAs("return value instrumentation")
        .contains("return value has been modified");
    assertThat(appOutput)
        .describedAs("argument value instrumentation")
        .contains("argument has been modified");
    assertThat(appOutput).describedAs("virtual field support").contains("virtual field supported");
    assertThat(appOutput)
        .describedAs("local advice variable support")
        .contains("local advice variable supported");
    if (declarative.isEmpty()) {
      assertThat(output).doesNotContain("JacksonDeclarativeConfigurationMapper");
    } else {
      assertThat(output).contains("JacksonDeclarativeConfigurationMapper");
    }
    if (declarative.equals("yaml")) {
      assertThat(output).contains("SnakeYamlDeclarativeConfigurationParser");
    } else {
      assertThat(output).doesNotContain("SnakeYamlDeclarativeConfigurationParser");
    }
  }
}
