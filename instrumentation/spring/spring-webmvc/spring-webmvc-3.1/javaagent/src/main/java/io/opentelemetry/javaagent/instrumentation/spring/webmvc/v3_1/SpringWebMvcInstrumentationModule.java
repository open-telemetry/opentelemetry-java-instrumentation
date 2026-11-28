/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.webmvc.v3_1;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class SpringWebMvcInstrumentationModule extends InstrumentationModule {

  public SpringWebMvcInstrumentationModule() {
    super("spring-webmvc-3.1", "spring-webmvc");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // removed in Servlet 5.0 (renamed to jakarta.servlet)
    return hasClassesNamed("javax.servlet.Filter");
  }

  @Override
  public boolean isHelperClass(String className) {
    // filter on prefix due to inner classes
    return className.startsWith(
        "io.opentelemetry.javaagent.instrumentation.spring.webmvc.v3_1.OpenTelemetryHandlerMappingFilter");
  }

  @Override
  public List<String> exposedClassNames() {
    return singletonList(
        "io.opentelemetry.javaagent.instrumentation.spring.webmvc.v3_1.OpenTelemetryHandlerMappingFilter");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(new DispatcherServletInstrumentation(), new HandlerAdapterInstrumentation()));
  }
}
