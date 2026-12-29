/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.finatra.v18_9;

import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class FinatraInstrumentationModule extends InstrumentationModule {
  public FinatraInstrumentationModule() {
    super("finatra-18.9", "finatra");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new FinatraRouteInstrumentation(),
        new FinatraRouteBuilderInstrumentation(),
        new FinatraExceptionManagerInstrumentation());
  }
}
