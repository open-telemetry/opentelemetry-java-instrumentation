/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class TomcatLifecycleInstrumentationModule extends InstrumentationModule {

  public TomcatLifecycleInstrumentationModule() {
    super("tomcat-lifecycle-7.0", "tomcat-lifecycle");
  }

  @Override
  public boolean defaultEnabled() {
    // opt-in: enabling it adds spans that are not part of any request to every Tomcat application
    return false;
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new TomcatLifecycleInstrumentation(),
        new TomcatContainerInstrumentation(),
        new TomcatContextReloadInstrumentation());
  }
}
