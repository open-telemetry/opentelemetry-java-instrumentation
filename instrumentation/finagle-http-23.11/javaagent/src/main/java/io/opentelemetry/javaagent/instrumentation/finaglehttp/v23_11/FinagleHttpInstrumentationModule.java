/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.finaglehttp.v23_11;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class FinagleHttpInstrumentationModule extends InstrumentationModule {

  public FinagleHttpInstrumentationModule() {
    super("finagle-http-23.11", "finagle-http");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new BijectionsNettyInstrumentation(),
            new GenStreamingServerDispatcherInstrumentation(),
            new ChannelTransportInstrumentation(),
            new H2StreamChannelInitInstrumentation()));
  }

  @Override
  public List<String> injectedClassNames() {
    // these are injected so that they can access package-private members
    return unmodifiableList(
        asList(
            "com.twitter.finagle.ChannelTransportHelpers",
            "com.twitter.finagle.Netty4HttpPackageHelpers",
            "io.netty.channel.OpenTelemetryChannelInitializerDelegate"));
  }

  @Override
  public boolean isHelperClass(String className) {
    return className.equals("com.twitter.finagle.ChannelTransportHelpers")
        || className.equals("com.twitter.finagle.Netty4HttpPackageHelpers")
        || className.equals("io.netty.channel.OpenTelemetryChannelInitializerDelegate");
  }
}
