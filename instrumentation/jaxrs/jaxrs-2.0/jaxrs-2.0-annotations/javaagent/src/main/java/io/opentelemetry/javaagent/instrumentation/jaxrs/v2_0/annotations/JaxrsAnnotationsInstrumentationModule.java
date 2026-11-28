/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jaxrs.v2_0.annotations;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.bootstrap.internal.ExperimentalConfig;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class JaxrsAnnotationsInstrumentationModule extends InstrumentationModule {
  public JaxrsAnnotationsInstrumentationModule() {
    // Default-off annotations must not share the jaxrs selector with default-on providers.
    super("jaxrs-2.0-annotations", "jaxrs-annotations");
  }

  // require jax-rs 2
  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // added in 2.0, removed in 3.0.0 (renamed to jakarta.ws.rs)
    return hasClassesNamed("javax.ws.rs.core.Configurable");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new ContainerRequestFilterInstrumentation(),
            new DefaultRequestContextInstrumentation(),
            new JaxrsAnnotationsInstrumentation(),
            new JaxrsAsyncResponseInstrumentation()));
  }

  @Override
  public boolean defaultEnabled() {
    // This instrumentation produces controller telemetry and sets http route. Http route is set by
    // this instrumentation only when it was not already set by a jax-rs framework instrumentation.
    // This instrumentation uses complex type matcher, disabling it can improve startup performance.
    return super.defaultEnabled() && ExperimentalConfig.get().controllerTelemetryEnabled();
  }
}
