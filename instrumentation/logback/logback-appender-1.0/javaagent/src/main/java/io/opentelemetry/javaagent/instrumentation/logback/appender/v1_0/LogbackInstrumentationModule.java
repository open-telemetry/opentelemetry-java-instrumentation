/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0;

import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class LogbackInstrumentationModule extends InstrumentationModule {

  public LogbackInstrumentationModule() {
    super("logback-appender-1.0", "logback-appender", "logback");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new LogbackInstrumentation(),
        new LoggingEventInstrumentation(),
        new AsyncAppenderInstrumentation());
  }
}
