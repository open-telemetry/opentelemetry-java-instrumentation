/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vaadin.v14_2;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.internal.ExperimentalInstrumentationModule;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class VaadinInstrumentationModule extends InstrumentationModule
    implements ExperimentalInstrumentationModule {

  public VaadinInstrumentationModule() {
    super("vaadin-14.2", "vaadin");
  }

  @Override
  public void registerVirtualFields(VirtualFieldRegistration registration) {
    // Older Flow versions lack RouteTarget, so VaadinRoute looks it up at runtime.
    // Without a RouteTarget.class literal, Muzzle can't register the virtual field automatically.
    registration.register(VaadinRoute.ROUTE_TARGET, String.class.getName());
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // added in 14.2
    return hasClassesNamed("com.vaadin.flow.server.frontend.installer.NodeInstaller");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new VaadinServiceInstrumentation(),
        new RequestHandlerInstrumentation(),
        new RouteModelInstrumentation(),
        new ConfiguredRoutesInstrumentation(),
        new NavigationStateRendererInstrumentation(),
        new RpcInvocationHandlerInstrumentation(),
        new ClientCallableRpcInstrumentation());
  }
}
