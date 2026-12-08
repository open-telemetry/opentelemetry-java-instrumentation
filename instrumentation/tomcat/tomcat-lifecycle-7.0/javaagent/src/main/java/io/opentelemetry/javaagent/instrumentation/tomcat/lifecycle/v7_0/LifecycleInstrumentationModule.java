/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import static java.util.Collections.singletonList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class LifecycleInstrumentationModule extends InstrumentationModule {

  public LifecycleInstrumentationModule() {
    super("tomcat-lifecycle", "tomcat-lifecycle-7.0", "tomcat");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return singletonList(new LifecycleBaseInstrumentation());
  }
}
