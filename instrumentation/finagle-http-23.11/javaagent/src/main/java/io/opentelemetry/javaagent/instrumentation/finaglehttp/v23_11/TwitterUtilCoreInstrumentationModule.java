/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.finaglehttp.v23_11;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class TwitterUtilCoreInstrumentationModule extends InstrumentationModule {

  public TwitterUtilCoreInstrumentationModule() {
    super("finagle-http-23.11", "finagle-http");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new FutureInstrumentation(),
            new FuturePoolInstrumentation(),
            new PromiseKInstrumentation(),
            new PromiseInterruptibleInstrumentation(),
            new LocalSchedulerActivationInstrumentation()));
  }
}
