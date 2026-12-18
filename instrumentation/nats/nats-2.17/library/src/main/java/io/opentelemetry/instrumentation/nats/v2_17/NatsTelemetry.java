/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.nats.v2_17;

import io.nats.client.Connection;
import io.nats.client.Options;
import io.nats.client.impl.DispatcherFactory;
import io.nats.client.impl.OpenTelemetryDispatcherFactory;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.nats.v2_17.internal.NatsRequest;
import java.io.IOException;

/** Entrypoint for instrumenting NATS clients. */
public final class NatsTelemetry {
  private final Instrumenter<NatsRequest, NatsRequest> publishInstrumenter;
  private final Instrumenter<NatsRequest, NatsRequest> requestInstrumenter;
  private final Instrumenter<NatsRequest, NatsRequest> settleInstrumenter;
  private final Instrumenter<NatsRequest, Void> consumerProcessInstrumenter;

  /** Returns a new {@link NatsTelemetry} configured with the given {@link OpenTelemetry}. */
  public static NatsTelemetry create(OpenTelemetry openTelemetry) {
    return builder(openTelemetry).build();
  }

  /** Returns a new {@link NatsTelemetryBuilder} configured with the given {@link OpenTelemetry}. */
  public static NatsTelemetryBuilder builder(OpenTelemetry openTelemetry) {
    return new NatsTelemetryBuilder(openTelemetry);
  }

  NatsTelemetry(
      Instrumenter<NatsRequest, NatsRequest> publishInstrumenter,
      Instrumenter<NatsRequest, NatsRequest> requestInstrumenter,
      Instrumenter<NatsRequest, NatsRequest> settleInstrumenter,
      Instrumenter<NatsRequest, Void> consumerProcessInstrumenter) {
    this.publishInstrumenter = publishInstrumenter;
    this.requestInstrumenter = requestInstrumenter;
    this.settleInstrumenter = settleInstrumenter;
    this.consumerProcessInstrumenter = consumerProcessInstrumenter;
  }

  /**
   * Returns a {@link Connection} with telemetry instrumentation.
   *
   * <p>This method should be used together with {@link #instrument(Options.Builder)}. Consider using
   * {@link #createConnection(Options.Builder, ConnectionFactory)} or {@link
   * #createConnection(Options, ConnectionFactory)} instead.
   */
  public Connection instrument(Connection connection) {
    return OpenTelemetryConnection.wrap(
        connection,
        publishInstrumenter,
        requestInstrumenter,
        settleInstrumenter,
        consumerProcessInstrumenter);
  }

  /**
   * Returns a {@link Options.Builder} configured with telemetry instrumentation.
   *
   * <p>This method should be used together with {@link #instrument(Connection)}. Consider using
   * {@link #createConnection(Options.Builder, ConnectionFactory)} or {@link
   * #createConnection(Options, ConnectionFactory)} instead.
   */
  public Options.Builder instrument(Options.Builder options) {
    DispatcherFactory factory = options.build().getDispatcherFactory();

    if (factory == null) {
      factory = new DispatcherFactory();
    }

    return options.dispatcherFactory(
        new OpenTelemetryDispatcherFactory(factory, consumerProcessInstrumenter));
  }

  /**
   * Returns a {@link Options.Builder} configured with telemetry instrumentation.
   *
   * @deprecated Use {@link #instrument(Options.Builder)} instead. May be removed in the next minor
   *     release.
   */
  @Deprecated
  public Options.Builder configure(Options.Builder options) {
    return instrument(options);
  }

  /** Returns a {@link Connection} with telemetry instrumentation. */
  public Connection createConnection(Options options, ConnectionFactory<Options> connectionFactory)
      throws IOException, InterruptedException {
    return instrument(connectionFactory.create(instrument(new Options.Builder(options)).build()));
  }

  /** Returns a {@link Connection} with telemetry instrumentation. */
  public Connection createConnection(
      Options.Builder builder, ConnectionFactory<Options.Builder> connectionFactory)
      throws IOException, InterruptedException {
    return instrument(connectionFactory.create(instrument(builder)));
  }

  public interface ConnectionFactory<T> {
    Connection create(T options) throws IOException, InterruptedException;
  }
}
