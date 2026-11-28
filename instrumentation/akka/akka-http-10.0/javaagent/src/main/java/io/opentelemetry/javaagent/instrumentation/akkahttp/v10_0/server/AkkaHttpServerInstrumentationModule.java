/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.akkahttp.v10_0.server;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class AkkaHttpServerInstrumentationModule extends InstrumentationModule {
  public AkkaHttpServerInstrumentationModule() {
    super("akka-http-10.0", "akka-http-server", "akka-http", "akka");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // in GraphInterpreterInstrumentation we instrument a class that belongs to akka-streams, make
    // sure this runs only when akka-http is present to avoid muzzle failures
    // added in 10.0.0
    return hasClassesNamed("akka.http.scaladsl.HttpExt");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new HttpExtServerInstrumentation(),
            new MessageStartErrorInstrumentation(),
            new ParsingErrorHandlerInstrumentation(),
            new HttpServerAttributesInstrumentation(),
            new GraphInterpreterInstrumentation(),
            new AkkaHttpServerSourceInstrumentation()));
  }
}
