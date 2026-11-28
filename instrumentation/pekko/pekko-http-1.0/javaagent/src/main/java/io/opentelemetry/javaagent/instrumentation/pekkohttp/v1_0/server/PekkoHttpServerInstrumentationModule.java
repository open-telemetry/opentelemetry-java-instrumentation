/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.pekkohttp.v1_0.server;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class PekkoHttpServerInstrumentationModule extends InstrumentationModule {
  public PekkoHttpServerInstrumentationModule() {
    super("pekko-http-1.0", "pekko-http-server", "pekko-http", "pekko");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // in GraphInterpreterInstrumentation we instrument a class that belongs to pekko-streams, make
    // sure this runs only when pekko-http is present to avoid muzzle failures
    // added in 1.0.0
    return hasClassesNamed("org.apache.pekko.http.scaladsl.HttpExt");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new HttpExtServerInstrumentation(),
            new HttpPrepareAttributesInstrumentation(),
            new HttpServerBluePrintInstrumentation(),
            new GraphInterpreterInstrumentation(),
            new MessageStartErrorInstrumentation(),
            new ParsingErrorHandlerInstrumentation(),
            new PekkoHttpServerSourceInstrumentation(),
            new Http2ExtServerInstrumentation(),
            new Http2RequestParsingInstrumentation()));
  }
}
