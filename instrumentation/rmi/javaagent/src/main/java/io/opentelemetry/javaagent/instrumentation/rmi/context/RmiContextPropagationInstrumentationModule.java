/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi.context;

import static java.util.Arrays.asList;
import static java.util.Collections.singletonMap;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.internal.ExperimentalInstrumentationModule;
import io.opentelemetry.javaagent.instrumentation.rmi.context.client.RmiClientContextInstrumentation;
import io.opentelemetry.javaagent.instrumentation.rmi.context.server.RmiServerContextInstrumentation;
import io.opentelemetry.javaagent.instrumentation.rmi.context.server.RmiTransportInstrumentation;
import io.opentelemetry.javaagent.instrumentation.rmi.context.server.StreamRemoteCallInstrumentation;
import io.opentelemetry.javaagent.instrumentation.rmi.context.server.UnicastServerRefInstrumentation;
import java.rmi.Remote;
import java.util.List;
import java.util.Map;
import net.bytebuddy.utility.JavaModule;

@AutoService(InstrumentationModule.class)
public class RmiContextPropagationInstrumentationModule extends InstrumentationModule
    implements ExperimentalInstrumentationModule {
  public RmiContextPropagationInstrumentationModule() {
    super("rmi", "rmi-context-propagation");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new RmiClientContextInstrumentation(),
        new RmiServerContextInstrumentation(),
        new RmiTransportInstrumentation(),
        new StreamRemoteCallInstrumentation(),
        new UnicastServerRefInstrumentation());
  }

  @Override
  public Map<JavaModule, List<String>> jpmsModulesToOpen() {
    return singletonMap(
        JavaModule.ofType(Remote.class), asList("sun.rmi.server", "sun.rmi.transport"));
  }
}
