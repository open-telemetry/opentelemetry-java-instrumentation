/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.hibernate.reactive.v4_0;

import static java.util.concurrent.TimeUnit.SECONDS;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.instrumentation.hibernate.reactive.v2_0.AbstractHibernateReactiveTest;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.Persistence;
import org.junit.jupiter.api.extension.RegisterExtension;

class HibernateReactiveTest extends AbstractHibernateReactiveTest {

  @RegisterExtension
  static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes("io.opentelemetry.vertx-sql-client-5.0")
          .build();

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected EntityManagerFactory createEntityManagerFactory() throws Exception {
    return vertx
        .getOrCreateContext()
        .executeBlocking(() -> Persistence.createEntityManagerFactory("test-pu"))
        .toCompletionStage()
        .toCompletableFuture()
        .get(30, SECONDS);
  }
}
