/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jmx;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.config.bridge.DeclarativeConfigBridge;
import io.opentelemetry.instrumentation.jmx.JmxTelemetry;
import io.opentelemetry.instrumentation.jmx.JmxTelemetryBuilder;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.autoconfigure.declarativeconfig.DeclarativeConfiguration;
import io.opentelemetry.sdk.autoconfigure.spi.internal.DefaultConfigProperties;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.assertj.core.api.AbstractIterableAssert;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class JmxMetricInsightInstallerTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @Test
  void stableDefaults() {
    JmxTelemetryBuilder builder = mock(JmxTelemetryBuilder.class);
    JmxMetricInsightInstaller.configure(builder, config(emptyMap()));

    verify(builder)
        .setBundledMetricsSystemFilter(IncludeExclude.builder().setExcluded("jvm").build());
    verify(builder).setUnstableBundledMetricsFilter(IncludeExclude.builder().build());
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      nullValues = "unset",
      value = {
        "unset | unset | false",
        "'' | '' | false",
        "tomcat.unstable.* | unset | true",
        "* | tomcat.unstable.test | false",
        "unset | kafka.* | true",
        "unset | tomcat.unstable.test | false",
        "* | * | false",
        "tomcat.unstable.* | tomcat.unstable.test | false",
        "TOMCAT.* | unset | false",
        "tomcat.unstable.tes? | unset | true"
      })
  void unstableMetrics(String included, String excluded, boolean collectUnstable) {
    Map<String, String> properties = new HashMap<>();
    if (included != null) {
      properties.put("otel.jmx.metrics.unstable.included", included);
    }
    if (excluded != null) {
      properties.put("otel.jmx.metrics.unstable.excluded", excluded);
    }
    JmxTelemetryBuilder builder = JmxTelemetry.builder(testing.getOpenTelemetry());
    JmxMetricInsightInstaller.configure(builder, config(properties));
    cleanup.deferCleanup(builder.build().start());

    if (collectUnstable) {
      testing.waitAndAssertMetrics(
          "io.opentelemetry.jmx",
          metric -> metric.hasName("tomcat.stable.test"),
          metric -> metric.hasName("tomcat.unstable.test"));
    } else {
      testing.waitAndAssertMetrics(
          "io.opentelemetry.jmx", metric -> metric.hasName("tomcat.stable.test"));
      testing.waitAndAssertMetrics(
          "io.opentelemetry.jmx", "tomcat.unstable.test", AbstractIterableAssert::isEmpty);
    }
  }

  @Test
  void unstableInclusion() {
    JmxTelemetryBuilder builder = mock(JmxTelemetryBuilder.class);
    JmxMetricInsightInstaller.configure(
        builder, config(singletonMap("otel.jmx.metrics.unstable.included", "tomcat.*,kafka.*")));

    verify(builder)
        .setBundledMetricsSystemFilter(IncludeExclude.builder().setExcluded("jvm").build());
    verify(builder)
        .setUnstableBundledMetricsFilter(
            IncludeExclude.builder().setIncluded("tomcat.*", "kafka.*").build());
  }

  @Test
  void normalFilters() {
    Map<String, String> properties = new HashMap<>();
    properties.put("otel.jmx.metrics.included", "tomcat.*");
    properties.put("otel.jmx.metrics.excluded", "tomcat.unstable.test");
    JmxTelemetryBuilder builder = mock(JmxTelemetryBuilder.class);
    JmxMetricInsightInstaller.configure(builder, config(properties));

    verify(builder)
        .setMetrics(
            IncludeExclude.builder()
                .setIncluded("tomcat.*")
                .setExcluded("tomcat.unstable.test")
                .build());
  }

  @Test
  void collectsStableMetricsByDefault() {
    JmxTelemetryBuilder builder = JmxTelemetry.builder(testing.getOpenTelemetry());
    JmxMetricInsightInstaller.configure(builder, config(emptyMap()));
    cleanup.deferCleanup(builder.build().start());

    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx", metric -> metric.hasName("tomcat.stable.test"));
  }

  @Test
  void collectsOptedInMetrics() {
    JmxTelemetryBuilder builder = JmxTelemetry.builder(testing.getOpenTelemetry());
    JmxMetricInsightInstaller.configure(
        builder, config(singletonMap("otel.jmx.metrics.unstable.included", "tomcat.*")));
    cleanup.deferCleanup(builder.build().start());

    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx",
        metric ->
            metric
                .hasName("tomcat.stable.test")
                .satisfies(
                    data -> assertThat(data.getInstrumentationScopeInfo().getSchemaUrl()).isNull()),
        metric ->
            metric
                .hasName("tomcat.unstable.test")
                .satisfies(data ->
                    assertThat(data.getInstrumentationScopeInfo().getSchemaUrl()).isNull()));
  }

  @Test
  void excludesOptedInMetrics() {
    Map<String, String> properties = new HashMap<>();
    properties.put("otel.jmx.metrics.unstable.included", "tomcat.*");
    properties.put("otel.jmx.metrics.included", "tomcat.*");
    properties.put("otel.jmx.metrics.excluded", "tomcat.unstable.test");
    JmxTelemetryBuilder builder = JmxTelemetry.builder(testing.getOpenTelemetry());
    JmxMetricInsightInstaller.configure(builder, config(properties));
    cleanup.deferCleanup(builder.build().start());

    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx", metric -> metric.hasName("tomcat.stable.test"));
  }

  @Test
  void customFileIgnoresUnstableSelector(@TempDir Path directory) throws IOException {
    Path rules = directory.resolve("custom-jmx.yaml");
    Files.write(
        rules,
        ("rules:\n"
                + "  - bean: java.lang:type=Threading\n"
                + "    metricAttribute:\n"
                + "      test.source: const(custom)\n"
                + "    mapping:\n"
                + "      ThreadCount:\n"
                + "        metric: tomcat.unstable.test\n"
                + "        type: gauge\n"
                + "        unit: '{thread}'\n"
                + "        desc: Current number of threads.\n")
            .getBytes(UTF_8));
    JmxTelemetryBuilder builder = JmxTelemetry.builder(testing.getOpenTelemetry());
    Map<String, String> properties = new HashMap<>();
    properties.put("otel.jmx.config", rules.toString());
    properties.put("otel.jmx.metrics.unstable.excluded", "*");
    JmxMetricInsightInstaller.configure(builder, config(properties));
    cleanup.deferCleanup(builder.build().start());

    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx",
        metric -> metric.hasName("tomcat.stable.test"),
        metric ->
            metric
                .hasName("tomcat.unstable.test")
                .hasLongGaugePointsSatisfying(point ->
                    point.hasAttributes(Attributes.of(stringKey("test.source"), "custom"))));
  }

  @Test
  void validInlineJmxRulesFromDeclarativeConfig() throws IOException {
    DeclarativeConfigProperties config;
    try (InputStream input = getClass().getResourceAsStream("/jmx-declarative-config.yaml")) {
      config =
          DeclarativeConfiguration.toConfigProperties(DeclarativeConfiguration.parse(input))
              .get("instrumentation/development")
              .get("java")
              .get("jmx");
    }
    JmxTelemetryBuilder builder = JmxTelemetry.builder(testing.getOpenTelemetry());
    JmxMetricInsightInstaller.configure(builder, config);
    cleanup.deferCleanup(builder.build().start());

    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx",
        metric ->
            metric
                .hasName("custom.test.embedded")
                .hasUnit("{thread}")
                .hasDescription("Current number of threads.")
                .hasLongGaugePointsSatisfying(point ->
                    point.hasAttributes(Attributes.of(stringKey("test.source"), "declarative"))));

    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx", "custom.test.excluded", metrics -> metrics.isEmpty());
    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx", "other.test.not-included", metrics -> metrics.isEmpty());
    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx", "tomcat.stable.test", metrics -> metrics.isEmpty());
    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx", "tomcat.unstable.test", AbstractIterableAssert::isEmpty);
  }

  @Test
  void invalidInlineRuleDoesNotPreventOtherInlineRules() throws IOException {
    DeclarativeConfigProperties config;
    try (InputStream input = getClass().getResourceAsStream("/jmx-declarative-invalid-rule.yaml")) {
      config =
          DeclarativeConfiguration.toConfigProperties(DeclarativeConfiguration.parse(input))
              .get("instrumentation/development")
              .get("java")
              .get("jmx");
    }
    JmxTelemetryBuilder builder = JmxTelemetry.builder(testing.getOpenTelemetry());
    JmxMetricInsightInstaller.configure(builder, config);
    cleanup.deferCleanup(builder.build().start());

    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx",
        metric -> metric.hasName("custom.test.first"),
        metric -> metric.hasName("custom.test.second"),
        metric -> metric.hasName("custom.test.after_invalid"));

    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx", "custom.test.invalid", AbstractIterableAssert::isEmpty);
  }

  @Test
  void invalidInlineJmxRulesDoNotPreventNonInlineMetrics(@TempDir Path directory)
      throws IOException {
    Path rules = directory.resolve("custom-jmx.yaml");
    Files.write(
        rules,
        ("rules:\n"
                + "  - bean: java.lang:type=Threading\n"
                + "    mapping:\n"
                + "      ThreadCount:\n"
                + "        metric: custom.test.from-file\n"
                + "        type: gauge\n"
                + "        unit: '{thread}'\n")
            .getBytes(UTF_8));
    // This is an invalid inline metric definition that will trigger error
    Map<String, Object> inlineMetric = new HashMap<>();
    inlineMetric.put("metric", "custom.test.invalid-inline");
    inlineMetric.put("type", "invalid");
    inlineMetric.put("unit", "{thread}");
    Map<String, Object> inlineRule = new HashMap<>();
    inlineRule.put("bean", "java.lang:type=Threading");
    inlineRule.put("mapping", singletonMap("ThreadCount", inlineMetric));

    Map<String, Object> properties = new HashMap<>();
    properties.put("config", singletonList(rules.toString()));
    properties.put("rules", singletonList(inlineRule));
    DeclarativeConfigProperties config = DeclarativeConfiguration.toConfigProperties(properties);

    JmxTelemetryBuilder builder = JmxTelemetry.builder(testing.getOpenTelemetry());
    JmxMetricInsightInstaller.configure(builder, config);
    cleanup.deferCleanup(builder.build().start());

    // Bundled and file-defined metrics must still be emitted when the inline rule is rejected.
    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx",
        metric -> metric.hasName("tomcat.stable.test"),
        metric -> metric.hasName("custom.test.from-file").hasUnit("{thread}"));

    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx", "custom.test.invalid-inline", AbstractIterableAssert::isEmpty);
  }

  @Test
  void customFileUsesNormalExclusions(@TempDir Path directory) throws IOException {
    Path rules = directory.resolve("custom-jmx.yaml");
    Files.write(
        rules,
        ("rules:\n"
                + "  - bean: java.lang:type=Threading\n"
                + "    mapping:\n"
                + "      ThreadCount:\n"
                + "        metric: custom.test.excluded\n"
                + "        type: gauge\n"
                + "        unit: '{thread}'\n")
            .getBytes(UTF_8));
    Map<String, String> properties = new HashMap<>();
    properties.put("otel.jmx.config", rules.toString());
    properties.put("otel.jmx.metrics.excluded", "custom.*");
    JmxTelemetryBuilder builder = JmxTelemetry.builder(testing.getOpenTelemetry());
    JmxMetricInsightInstaller.configure(builder, config(properties));
    cleanup.deferCleanup(builder.build().start());

    testing.waitAndAssertMetrics(
        "io.opentelemetry.jmx", metric -> metric.hasName("tomcat.stable.test"));
  }

  private static DeclarativeConfigProperties config(Map<String, String> properties) {
    return DeclarativeConfigBridge.createInstrumentationConfig(
            DefaultConfigProperties.createFromMap(properties))
        .getInstrumentationConfig()
        .get("java")
        .get("jmx");
  }
}
