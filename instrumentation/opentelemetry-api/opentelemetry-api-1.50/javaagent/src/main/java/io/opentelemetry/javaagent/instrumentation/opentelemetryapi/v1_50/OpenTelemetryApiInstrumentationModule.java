/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_50;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Collections.singletonList;
import static net.bytebuddy.matcher.ElementMatchers.not;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class OpenTelemetryApiInstrumentationModule extends InstrumentationModule {
  public OpenTelemetryApiInstrumentationModule() {
    super("opentelemetry-api-1.50", "opentelemetry-api");
  }

  @Override
  public boolean defaultEnabled() {
    return true;
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // this instrumentation module targets opentelemetry-api
    // added in 1.42
    return hasClassesNamed("application.io.opentelemetry.api.common.Value")
        .and(
            // artifact presence gate (defer to the incubator module)
            // added in opentelemetry-api-incubator 1.40
            not(hasClassesNamed("application.io.opentelemetry.api.incubator.logs.ExtendedLogger"))
                // Allow versions with ExtendedAttributes: test infrastructure needs the incubator.
                .or(
                    hasClassesNamed(
                        // added in opentelemetry-api-incubator 1.50,
                        // removed in opentelemetry-api-incubator 1.63
                        "application.io.opentelemetry.api.incubator.common.ExtendedAttributes")));
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return singletonList(new OpenTelemetryInstrumentation());
  }
}
