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
import io.opentelemetry.javaagent.extension.instrumentation.internal.AgentDistributionConfig;
import io.opentelemetry.javaagent.extension.instrumentation.internal.ExperimentalInstrumentationModule;
import java.rmi.Remote;
import java.util.List;
import java.util.Map;
import net.bytebuddy.utility.JavaModule;

@AutoService(InstrumentationModule.class)
public class RmiServerDispatchInstrumentationModule extends InstrumentationModule
    implements ExperimentalInstrumentationModule {

  public RmiServerDispatchInstrumentationModule() {
    super("internal-rmi-server-dispatch");
  }

  @Override
  public boolean defaultEnabled() {
    AgentDistributionConfig config = AgentDistributionConfig.get();
    boolean defaultEnabled = config.isInstrumentationDefaultEnabled();
    return config.isInstrumentationEnabled(asList("rmi", "rmi-server"), defaultEnabled)
        || config.isInstrumentationEnabled(asList("spring-rmi-4.0", "spring-rmi"), defaultEnabled);
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(new RmiTransportInstrumentation(), new UnicastServerRefInstrumentation());
  }

  @Override
  public Map<JavaModule, List<String>> jpmsModulesToOpen() {
    return singletonMap(
        JavaModule.ofType(Remote.class), asList("sun.rmi.server", "sun.rmi.transport"));
  }
}
