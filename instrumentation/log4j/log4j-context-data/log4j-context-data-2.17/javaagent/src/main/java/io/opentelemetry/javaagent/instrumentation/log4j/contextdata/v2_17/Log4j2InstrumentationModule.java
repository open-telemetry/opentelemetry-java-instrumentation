/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class Log4j2InstrumentationModule extends InstrumentationModule {
  static final String CONTEXT_DATA_BRIDGE =
      "io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17.ContextDataInjectorBridge";

  public Log4j2InstrumentationModule() {
    super("log4j-context-data-2.17", "log4j-context-data", "log4j");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    return hasClassesNamed(
        // added in 2.17.0 and backported to 2.12.3
        "org.apache.logging.log4j.core.lookup.ConfigurationStrSubstitutor",
        // added in 2.15.0
        "org.apache.logging.log4j.core.config.arbiters.DefaultArbiter");
  }

  @Override
  public List<String> injectedClassNames() {
    // The agent grants named Log4j modules access to their loader's unnamed module.
    return singletonList(CONTEXT_DATA_BRIDGE);
  }

  @Override
  public List<String> exposedClassNames() {
    // The bridge calls the helper loaded alongside the isolated injector advice.
    return singletonList(
        "io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17.ContextDataInjectorHelper");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new ThreadContextDataInjectorInstrumentation(), new LogEventContextDataInstrumentation());
  }
}
