/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.docs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.exc.MismatchedInputException;
import com.fasterxml.jackson.databind.exc.ValueInstantiationException;
import io.opentelemetry.instrumentation.docs.internal.EmittedEvents;
import io.opentelemetry.instrumentation.docs.internal.EmittedMetrics;
import io.opentelemetry.instrumentation.docs.internal.EmittedSpans;
import io.opentelemetry.instrumentation.docs.internal.InstrumentationMetadata;
import io.opentelemetry.instrumentation.docs.internal.InstrumentationModule;
import io.opentelemetry.instrumentation.docs.internal.TelemetryMerger;
import io.opentelemetry.instrumentation.docs.parsers.EmittedScopeParser;
import io.opentelemetry.instrumentation.docs.parsers.EventParser;
import io.opentelemetry.instrumentation.docs.parsers.GradleParser;
import io.opentelemetry.instrumentation.docs.parsers.MetricParser;
import io.opentelemetry.instrumentation.docs.parsers.ModuleParser;
import io.opentelemetry.instrumentation.docs.parsers.SpanParser;
import io.opentelemetry.instrumentation.docs.utils.FileManager;
import io.opentelemetry.instrumentation.docs.utils.InstrumentationPath;
import io.opentelemetry.instrumentation.docs.utils.YamlHelper;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import javax.annotation.Nullable;

/**
 * Analyzes instrumentation modules by extracting version information, metrics, spans, and metadata
 * from various source files.
 */
class InstrumentationAnalyzer {

  private static final Logger logger = Logger.getLogger(InstrumentationAnalyzer.class.getName());

  private final FileManager fileManager;

  InstrumentationAnalyzer(FileManager fileManager) {
    this.fileManager = fileManager;
  }

  /**
   * Analyzes all instrumentation modules found in the root directory.
   *
   * @return a list of analyzed {@link InstrumentationModule}
   * @throws IOException if file operations fail
   */
  public List<InstrumentationModule> analyze() throws IOException {
    List<InstrumentationPath> paths = fileManager.getInstrumentationPaths();
    List<InstrumentationModule> modules = ModuleParser.convertToModules(paths);

    List<InstrumentationModule> additionalModules = new ArrayList<>();
    for (InstrumentationModule module : modules) {
      enrichModule(module);
      for (Map.Entry<String, InstrumentationMetadata> entry :
          module.getMetadata().getAdditionalInstrumentations().entrySet()) {
        InstrumentationModule additionalModule =
            new InstrumentationModule.Builder(entry.getKey())
                .srcPath(module.getSrcPath())
                .namespace(module.getNamespace())
                .group(module.getGroup())
                .scope(module.getScopeInfo())
                .metadata(entry.getValue())
                .build();
        additionalModule.setAgentTargetVersions(getVersionInformation(additionalModule));
        additionalModules.add(additionalModule);
      }
    }
    modules.addAll(additionalModules);

    return modules;
  }

  private void enrichModule(InstrumentationModule module) throws IOException {
    InstrumentationMetadata metaData = getMetadata(module);
    if (metaData != null) {
      module.setMetadata(metaData);
    }

    module.setAgentTargetVersions(getVersionInformation(module));

    InstrumentationScopeInfo scopeInfo = EmittedScopeParser.getScope(fileManager, module);
    if (scopeInfo != null) {
      module.setScopeInfo(scopeInfo);
    }

    // Handle telemetry merging (manual + emitted)
    setMergedTelemetry(module, metaData);
  }

  @Nullable
  private InstrumentationMetadata getMetadata(InstrumentationModule module)
      throws JsonProcessingException {
    String metadataFile = fileManager.getMetaDataFile(module.getSrcPath());
    if (metadataFile == null) {
      return null;
    }
    try {
      return YamlHelper.metaDataParser(metadataFile);
    } catch (ValueInstantiationException | MismatchedInputException e) {
      logger.severe("Error parsing metadata file for " + module.getInstrumentationName());
      throw e;
    }
  }

  private Set<String> getVersionInformation(InstrumentationModule module) {
    Path moduleRoot = fileManager.rootDir().resolve(module.getSrcPath());
    List<Path> gradleFiles = fileManager.findBuildGradleFiles(module.getSrcPath());
    return GradleParser.extractVersions(moduleRoot, gradleFiles, module);
  }

  /**
   * Sets merged telemetry data on the module, combining manual telemetry from metadata.yaml with
   * emitted telemetry from .telemetry files.
   */
  private void setMergedTelemetry(
      InstrumentationModule module, @Nullable InstrumentationMetadata metadata) throws IOException {
    Map<String, List<EmittedMetrics.Metric>> emittedMetrics =
        MetricParser.getMetrics(module, fileManager);
    Map<String, List<EmittedSpans.Span>> emittedSpans = SpanParser.getSpans(module, fileManager);

    // Events are collected from tests only, there is no manual authoring path for them. They still
    // honor override_telemetry, which means "ignore the auto-generated .telemetry files".
    Map<String, List<EmittedEvents.Event>> emittedEvents =
        metadata != null && metadata.getOverrideTelemetry()
            ? new HashMap<>()
            : EventParser.getEvents(module, fileManager);
    module.setEvents(emittedEvents);

    if (metadata != null && !metadata.getAdditionalTelemetry().isEmpty()) {
      TelemetryMerger.MergedTelemetryData merged =
          TelemetryMerger.merge(
              metadata.getAdditionalTelemetry(),
              metadata.getOverrideTelemetry(),
              emittedMetrics,
              emittedSpans,
              module.getInstrumentationName());

      module.setMetrics(merged.metrics());
      module.setSpans(merged.spans());
    } else {
      // No manual telemetry, use emitted only
      module.setMetrics(emittedMetrics);
      module.setSpans(emittedSpans);
    }
  }
}
