/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jmx;

import static io.opentelemetry.instrumentation.api.incubator.config.internal.SelectorConfig.Stability.STABLE;
import static java.util.Collections.emptyList;
import static java.util.logging.Level.SEVERE;

import com.google.auto.service.AutoService;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.incubator.config.internal.SelectorConfig;
import io.opentelemetry.instrumentation.jmx.JmxTelemetry;
import io.opentelemetry.instrumentation.jmx.JmxTelemetryBuilder;
import io.opentelemetry.instrumentation.jmx.internal.Internal;
import io.opentelemetry.javaagent.extension.AgentListener;
import io.opentelemetry.javaagent.extension.instrumentation.internal.AgentDistributionConfig;
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/** An {@link AgentListener} that enables JMX metrics during agent startup. */
@AutoService(AgentListener.class)
public class JmxMetricInsightInstaller implements AgentListener {

  private static final Logger logger = Logger.getLogger(JmxMetricInsightInstaller.class.getName());
  private static final String INSTRUMENTATION_NAME = "jmx";
  private static final AtomicBoolean deprecatedUnstableInclusionWarned = new AtomicBoolean();

  @Override
  public void afterAgent(AutoConfiguredOpenTelemetrySdk autoConfiguredSdk) {
    DeclarativeConfigProperties config =
        DeclarativeConfigUtil.getInstrumentationConfig(
            GlobalOpenTelemetry.get(), INSTRUMENTATION_NAME);

    if (!AgentDistributionConfig.get().isInstrumentationEnabled(INSTRUMENTATION_NAME)) {
      return;
    }

    JmxTelemetryBuilder jmx =
        JmxTelemetry.builder(GlobalOpenTelemetry.get())
            .beanDiscoveryDelay(
                Duration.ofMillis(
                    config.get("discovery").getLong("delay", Duration.ofMinutes(1).toMillis())));

    configure(jmx, config);
    jmx.build().start();
  }

  // visible for testing
  static void configure(JmxTelemetryBuilder jmx, DeclarativeConfigProperties config) {
    config.getScalarList("config", String.class, emptyList()).stream()
        .map(Paths::get)
        .forEach(path -> addFileRules(path, jmx));

    addInlineRules(config, jmx);

    DeclarativeConfigProperties unstable = config.get("metrics").get("unstable");
    IncludeExclude unstableMetrics =
        IncludeExclude.builder()
            .setIncluded(unstable.getScalarList("included", String.class, emptyList()))
            .setExcluded(unstable.getScalarList("excluded", String.class, emptyList()))
            .build();
    if (unstableMetrics.isEmpty()) {
      List<String> deprecatedIncluded =
          config
              .get("metrics")
              .get("experimental")
              .getScalarList("included", String.class, emptyList());
      if (!deprecatedIncluded.isEmpty()) {
        unstableMetrics = IncludeExclude.builder().setIncluded(deprecatedIncluded).build();
        if (deprecatedUnstableInclusionWarned.compareAndSet(false, true)) {
          logger.warning(
              "otel.jmx.metrics.experimental.included (java.jmx.metrics.experimental.included in"
                  + " declarative configuration) is deprecated. Use otel.jmx.metrics.unstable.included"
                  + " (java.jmx.metrics.unstable.included) instead.");
        }
      }
    }
    // JVM rules overlap with runtime-telemetry.
    jmx.setBundledMetricsSystemFilter(IncludeExclude.builder().setExcluded("jvm").build());
    jmx.setUnstableBundledMetricsFilter(unstableMetrics);

    // include/exclude metrics by name
    IncludeExclude metrics =
        SelectorConfig.resolve(config, INSTRUMENTATION_NAME, "metrics", STABLE);
    if (metrics != null) {
      jmx.setMetrics(metrics);
    }
  }

  private static void addInlineRules(DeclarativeConfigProperties config, JmxTelemetryBuilder jmx) {
    for (DeclarativeConfigProperties rule : config.getStructuredList("rules", emptyList())) {
      try {
        Internal.addRule(jmx, DeclarativeConfigProperties.toMap(rule));
      } catch (RuntimeException e) {
        logger.log(SEVERE, "Error while loading an inline JMX rule", e);
      }
    }
  }

  private static void addFileRules(Path path, JmxTelemetryBuilder builder) {
    try {
      builder.addRules(path);
    } catch (RuntimeException e) {
      // for now only log JMX metric configuration errors as they do not prevent agent startup
      logger.log(SEVERE, "Error while loading JMX configuration from " + path, e);
    }
  }
}
