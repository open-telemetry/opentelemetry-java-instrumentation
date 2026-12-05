/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.nats.v2_17;

import io.nats.client.Connection;
import io.nats.client.Nats;
import io.nats.client.Options;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.io.IOException;
import java.time.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.RegisterExtension;

class NatsRequestTest extends AbstractNatsRequestTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected Connection createConnection(Options options) throws IOException, InterruptedException {
    return NatsTelemetry.create(testing.getOpenTelemetry())
        .createConnection(options, Nats::connect);
  }

  @BeforeAll
  static void wrapConnection() throws IOException, InterruptedException {
    NatsTelemetry telemetry = NatsTelemetry.create(testing.getOpenTelemetry());
    Connection instrumentedConnection =
        telemetry.createConnection(
            Options.builder().server(connection.getConnectedUrl()).build(), Nats::connect);
    cleanup.deferAfterAll(() -> instrumentedConnection.drain(Duration.ZERO));
    connection = instrumentedConnection;
  }
}
