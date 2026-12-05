/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.emptyMap;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import jvmbootstraptest.AgentLoadedChecker;
import jvmbootstraptest.ApplicationMain;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

// the configuration file is read before a logging implementation is selected, so its error goes
// through the early log buffer: it's replayed when logging is initialized, discarded when logging
// is
// disabled, and printed to stderr when startup fails before logging is initialized
class EarlyAgentLoggingTest {

  private static final String MISSING_CONFIG_FILE = "/does/not/exist/otel.properties";
  private static final String CONFIG_FILE_ERROR =
      "Configuration file \"" + MISSING_CONFIG_FILE + "\" not found.";
  private static final String STARTUP_FAILURE = "OpenTelemetry Javaagent failed to start";
  private static final String FAILING_LOGGING_CUSTOMIZER =
      "jvmbootstraptest.FailingLoggingCustomizer";

  @TempDir Path tempDir;

  @Test
  void logsBufferedErrorOnceAfterLoggingIsInitialized() throws Exception {
    IntegrationTestUtils.ProcessResult result = runAgentLoadedChecker();

    assertThat(result.getExitCode()).isZero();
    assertThat(result.getOutput())
        .doesNotContain(STARTUP_FAILURE)
        .containsOnlyOnce(CONFIG_FILE_ERROR);
  }

  @Test
  void discardsBufferedErrorWhenLoggingIsDisabled() throws Exception {
    IntegrationTestUtils.ProcessResult result =
        runAgentLoadedChecker("-Dotel.javaagent.logging=none");

    assertThat(result.getExitCode()).isZero();
    assertThat(result.getOutput())
        .doesNotContain(STARTUP_FAILURE)
        .doesNotContain(CONFIG_FILE_ERROR);
  }

  // discovery fails before a logging customizer is selected, init after
  @ParameterizedTest
  @ValueSource(strings = {"discovery", "init"})
  void printsBufferedErrorOnceWhenLoggingCustomizerFails(String failIn) throws Exception {
    IntegrationTestUtils.ProcessResult result =
        runAgent(
            ApplicationMain.class.getName(),
            new String[0],
            "-Dotel.javaagent.extensions=" + createFailingLoggingCustomizerExtension(),
            "-Dotel.javaagent.logging=failing",
            "-Dtest.logging-customizer.fail-in=" + failIn);

    String failure = "logging customizer failed in " + failIn;
    String output = result.getOutput();
    assertThat(result.getExitCode()).isZero();
    assertThat(output)
        .contains(ApplicationMain.RAN)
        .contains(failure)
        .containsOnlyOnce(CONFIG_FILE_ERROR);
    assertThat(output.indexOf(CONFIG_FILE_ERROR)).isLessThan(output.indexOf(failure));
  }

  // copies the class file instead of loading the class, since it implements an interface that only
  // exists inside the agent
  private Path createFailingLoggingCustomizerExtension() throws IOException {
    String classFile = FAILING_LOGGING_CUSTOMIZER.replace('.', '/') + ".class";
    Path jar = tempDir.resolve("failing-logging-customizer.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar));
        InputStream in =
            requireNonNull(
                EarlyAgentLoggingTest.class.getClassLoader().getResourceAsStream(classFile))) {
      out.putNextEntry(
          new JarEntry("META-INF/services/io.opentelemetry.javaagent.tooling.LoggingCustomizer"));
      out.write(FAILING_LOGGING_CUSTOMIZER.getBytes(UTF_8));
      out.closeEntry();
      out.putNextEntry(new JarEntry(classFile));
      byte[] buffer = new byte[8192];
      int read;
      while ((read = in.read(buffer)) != -1) {
        out.write(buffer, 0, read);
      }
      out.closeEntry();
    }
    return jar;
  }

  private static IntegrationTestUtils.ProcessResult runAgentLoadedChecker(String... extraJvmArgs)
      throws Exception {
    return runAgent(
        AgentLoadedChecker.class.getName(),
        new String[] {IntegrationTestUtils.getAgentJarPath()},
        extraJvmArgs);
  }

  private static IntegrationTestUtils.ProcessResult runAgent(
      String mainClassName, String[] mainArgs, String... extraJvmArgs) throws Exception {
    List<String> jvmArgs = new ArrayList<>();
    jvmArgs.add("-Dotel.javaagent.configuration-file=" + MISSING_CONFIG_FILE);
    jvmArgs.add("-Dotel.traces.exporter=none");
    jvmArgs.add("-Dotel.metrics.exporter=none");
    jvmArgs.add("-Dotel.logs.exporter=none");
    Collections.addAll(jvmArgs, extraJvmArgs);
    return IntegrationTestUtils.runOnSeparateJvmAndCaptureOutput(
        mainClassName,
        jvmArgs.toArray(new String[0]),
        mainArgs,
        emptyMap(),
        System.getProperty("java.class.path"),
        true);
  }
}
