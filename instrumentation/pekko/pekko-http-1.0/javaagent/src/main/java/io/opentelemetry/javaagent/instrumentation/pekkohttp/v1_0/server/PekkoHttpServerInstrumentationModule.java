/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.pekkohttp.v1_0.server;

import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class PekkoHttpServerInstrumentationModule extends InstrumentationModule {
  public PekkoHttpServerInstrumentationModule() {
    super("pekko-http-1.0", "pekko-http-server", "pekko-http", "pekko");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new HttpExtServerInstrumentation(),
        new HttpPrepareAttributesInstrumentation(),
        new HttpServerBluePrintInstrumentation(),
        new GraphInterpreterInstrumentation(),
        new MessageStartErrorInstrumentation(),
        new ParsingErrorHandlerInstrumentation(),
        new PekkoHttpServerSourceInstrumentation(),
        new Http2ExtServerInstrumentation(),
        new Http2RequestParsingInstrumentation());
  }
}
