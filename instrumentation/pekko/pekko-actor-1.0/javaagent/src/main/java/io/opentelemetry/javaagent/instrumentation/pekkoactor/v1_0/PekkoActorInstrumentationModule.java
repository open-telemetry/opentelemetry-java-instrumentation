/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.pekkoactor.v1_0;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class PekkoActorInstrumentationModule extends InstrumentationModule {
  public PekkoActorInstrumentationModule() {
    super("pekko-actor-1.0", "pekko-actor", "pekko");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new PekkoDispatcherInstrumentation(),
            new PekkoBatchingExecutorInstrumentation(),
            new PekkoActorCellInstrumentation(),
            new PekkoDefaultSystemMessageQueueInstrumentation(),
            new PekkoScheduleInstrumentation(),
            new PekkoStashSupportInstrumentation(),
            new PekkoUnstartedCellInstrumentation(),
            new PekkoMailboxInstrumentation()));
  }
}
