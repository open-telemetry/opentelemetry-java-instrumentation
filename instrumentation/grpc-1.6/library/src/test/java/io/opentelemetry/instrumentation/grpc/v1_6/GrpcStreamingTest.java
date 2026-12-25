/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import io.grpc.ManagedChannelBuilder;
import io.grpc.ServerBuilder;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import org.junit.jupiter.api.extension.RegisterExtension;

class GrpcStreamingTest extends AbstractGrpcStreamingTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Override
  protected ServerBuilder<?> configureServer(ServerBuilder<?> server) {
    GrpcTelemetry.builder(testing.getOpenTelemetry())
        .setCaptureExperimentalSpanAttributes(experimental().isEnabled())
        .setEmitMessageEvents(true)
        .build()
        .configureServerBuilder(server);
    return server;
  }

  @Override
  protected ManagedChannelBuilder<?> configureClient(ManagedChannelBuilder<?> client) {
    return client.intercept(
        GrpcTelemetry.builder(testing.getOpenTelemetry())
            .setCaptureExperimentalSpanAttributes(experimental().isEnabled())
            .setEmitMessageEvents(true)
            .build()
            .createClientInterceptor());
  }

  @Override
  protected boolean messageEventsEnabled() {
    return true;
  }

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }
}
