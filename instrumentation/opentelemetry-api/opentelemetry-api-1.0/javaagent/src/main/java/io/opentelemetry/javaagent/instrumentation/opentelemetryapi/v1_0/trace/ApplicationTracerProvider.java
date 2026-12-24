/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_0.trace;

import io.opentelemetry.api.trace.TracerProvider;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

public class ApplicationTracerProvider
    implements application.io.opentelemetry.api.trace.TracerProvider {

  private static final MethodHandle TRACE_PROVIDER_14 = getApplicationTracerProvider14();

  protected final ApplicationTracerFactory tracerFactory;
  protected final TracerProvider agentTracerProvider;

  public static application.io.opentelemetry.api.trace.TracerProvider create(
      TracerProvider agentTracerProvider) {
    if (TRACE_PROVIDER_14 != null) {
      try {
        return (application.io.opentelemetry.api.trace.TracerProvider)
            TRACE_PROVIDER_14.invoke(agentTracerProvider);
      } catch (Throwable t) {
        throw new IllegalStateException("Failed to create ApplicationTracerProvider", t);
      }
    }

    return new ApplicationTracerProvider(ApplicationTracer::new, agentTracerProvider);
  }

  protected ApplicationTracerProvider(
      ApplicationTracerFactory tracerFactory, TracerProvider agentTracerProvider) {
    this.tracerFactory = tracerFactory;
    this.agentTracerProvider = agentTracerProvider;
  }

  private static MethodHandle getApplicationTracerProvider14() {
    try {
      // this class is defined in opentelemetry-api-1.4
      Class<?> clazz =
          Class.forName(
              "io.opentelemetry.javaagent.instrumentation.opentelemetryapi.v1_4.trace.ApplicationTracerProvider14");
      return MethodHandles.lookup()
          .in(clazz)
          .findConstructor(clazz, MethodType.methodType(void.class, TracerProvider.class));
    } catch (ClassNotFoundException | NoSuchMethodException | IllegalAccessException ignored) {
      return null;
    }
  }

  @Override
  public application.io.opentelemetry.api.trace.Tracer get(String instrumentationName) {
    return tracerFactory.newTracer(agentTracerProvider.get(instrumentationName));
  }

  @Override
  public application.io.opentelemetry.api.trace.Tracer get(
      String instrumentationName, String instrumentationVersion) {
    return tracerFactory.newTracer(
        agentTracerProvider.get(instrumentationName, instrumentationVersion));
  }
}
