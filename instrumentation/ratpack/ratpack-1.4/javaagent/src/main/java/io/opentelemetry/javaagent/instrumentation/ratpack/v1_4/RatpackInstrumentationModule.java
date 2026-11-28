/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.ratpack.v1_4;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class RatpackInstrumentationModule extends InstrumentationModule {
  public RatpackInstrumentationModule() {
    super("ratpack-1.4", "ratpack");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new ContinuationInstrumentation(),
            new ContinuationStreamInstrumentation(),
            new DefaultExecutionInstrumentation(),
            new DefaultExecStarterInstrumentation(),
            new ExecutionBoundPublisherInstrumentation(),
            new ServerErrorHandlerInstrumentation(),
            new ServerRegistryInstrumentation()));
  }
}
