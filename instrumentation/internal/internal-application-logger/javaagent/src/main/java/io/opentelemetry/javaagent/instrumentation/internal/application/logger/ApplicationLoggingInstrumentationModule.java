/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.internal.application.logger;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.tooling.config.EarlyInitAgentConfig;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class ApplicationLoggingInstrumentationModule extends InstrumentationModule {

  public ApplicationLoggingInstrumentationModule() {
    super("internal-application-logger");
  }

  @Override
  public boolean defaultEnabled() {
    // only enable this instrumentation if the application logger is enabled
    return "application".equals(EarlyInitAgentConfig.get().getLogging());
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new LoggerFactoryInstrumentation(),
            new SpringApplicationInstrumentation(),
            new LoggingApplicationListenerInstrumentation()));
  }
}
