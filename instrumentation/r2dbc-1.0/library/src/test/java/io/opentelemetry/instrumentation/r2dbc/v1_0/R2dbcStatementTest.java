/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.r2dbc.v1_0;

import static io.opentelemetry.instrumentation.testing.junit.service.SemconvServiceStabilityUtil.maybeStablePeerService;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.reactor.v3_1.ContextPropagationOperator;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.r2dbc.proxy.ProxyConnectionFactory;
import io.r2dbc.spi.Connection;
import io.r2dbc.spi.ConnectionFactories;
import io.r2dbc.spi.ConnectionFactory;
import io.r2dbc.spi.ConnectionFactoryOptions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

class R2dbcStatementTest extends AbstractR2dbcStatementTest {

  @RegisterExtension
  private static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @RegisterExtension
  private static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private final ContextPropagationOperator tracingOperator = ContextPropagationOperator.create();

  @Override
  protected InstrumentationExtension getTesting() {
    return testing;
  }

  @BeforeAll
  void setup() {
    tracingOperator.registerOnEachOperator();
  }

  @AfterAll
  void stop() {
    tracingOperator.resetOnEachOperator();
  }

  @Test
  void readsMetadataFromTheQueryConnectionAfterResubscription() {
    ConnectionFactoryOptions options =
        ConnectionFactoryOptions.parse("r2dbc:h2:mem:///resubscribe");
    List<Connection> metadataConnections = new ArrayList<>();
    List<Connection> statementConnections = new ArrayList<>();
    ConnectionFactory recording =
        ProxyConnectionFactory.builder(ConnectionFactories.get(options))
            .onBeforeMethod(
                info -> {
                  if (!(info.getTarget() instanceof Connection)) {
                    return;
                  }
                  Connection connection = (Connection) info.getTarget();
                  if (info.getMethod().getName().equals("getMetadata")) {
                    metadataConnections.add(connection);
                  } else if (info.getMethod().getName().equals("createStatement")) {
                    statementConnections.add(connection);
                  }
                })
            .build();
    ConnectionFactory factory =
        R2dbcTelemetry.create(testing.getOpenTelemetry()).wrapConnectionFactory(recording, options);

    // r2dbc-pool subscribes to the same create() publisher for each connection it allocates.
    Mono<? extends Connection> create = Mono.from(factory.create());
    Duration timeout = Duration.ofSeconds(10);
    Connection first = create.block(timeout);
    cleanup.deferCleanup(() -> Mono.from(first.close()).block(timeout));
    Connection second = create.block(timeout);
    cleanup.deferCleanup(() -> Mono.from(second.close()).block(timeout));

    assertThat(
            Flux.from(first.createStatement("SELECT 42").execute())
                .flatMap(result -> result.map((row, metadata) -> row.get(0, Integer.class)))
                .single()
                .block(timeout))
        .isEqualTo(42);

    assertThat(statementConnections).hasSize(1);
    assertThat(metadataConnections).singleElement().isSameAs(statementConnections.get(0));
    testing.waitAndAssertTraces(
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasKind(SpanKind.CLIENT)));
  }

  @Override
  protected ConnectionFactory createProxyConnectionFactory(
      ConnectionFactoryOptions connectionFactoryOptions) {
    return R2dbcTelemetry.builder(testing.getOpenTelemetry())
        .addAttributesExtractor(
            AttributesExtractor.constant(maybeStablePeerService(), "test-peer-service"))
        .build()
        .wrapConnectionFactory(
            super.createProxyConnectionFactory(connectionFactoryOptions), connectionFactoryOptions);
  }
}
