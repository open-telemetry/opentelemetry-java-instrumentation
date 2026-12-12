/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0;

import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class ZioInstrumentationModule extends InstrumentationModule {

  public ZioInstrumentationModule() {
    super("zio-2.0", "zio");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(new ZioRuntimeInstrumentation(), new ZioFiberRuntimeInstrumentation());
  }
}
