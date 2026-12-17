/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.server;

import static java.util.Arrays.asList;
import static java.util.Collections.singletonMap;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.internal.ExperimentalInstrumentationModule;
import java.rmi.Remote;
import java.util.List;
import java.util.Map;
import net.bytebuddy.utility.JavaModule;

@AutoService(InstrumentationModule.class)
public class RmiServerInstrumentationModule extends InstrumentationModule
    implements ExperimentalInstrumentationModule {

  public RmiServerInstrumentationModule() {
    super("rmi", "rmi-server");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(new UnicastServerRefInstrumentation(), new RemoteServerInstrumentation());
  }

  @Override
  public Map<JavaModule, List<String>> jpmsModulesToOpen() {
    return singletonMap(
        JavaModule.ofType(Remote.class), asList("sun.rmi.server", "sun.rmi.transport"));
  }
}
