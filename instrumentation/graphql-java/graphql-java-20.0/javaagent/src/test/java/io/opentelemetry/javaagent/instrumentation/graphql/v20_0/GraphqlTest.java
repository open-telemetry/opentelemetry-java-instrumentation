/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.graphql.v20_0;

import graphql.GraphQL;
import io.opentelemetry.instrumentation.graphql.common.v12_0.AbstractGraphqlTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.junit.jupiter.api.extension.RegisterExtension;

class GraphqlTest extends AbstractGraphqlTest {

  private static final boolean DATA_FETCHER_ENABLED =
      Boolean.getBoolean("otel.instrumentation.graphql.data-fetcher.enabled");

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Override
  protected InstrumentationExtension getTesting() {
    return testing;
  }

  @Override
  protected void configure(GraphQL.Builder builder) {}

  @Override
  protected boolean dataFetcherInstrumentationEnabled() {
    return DATA_FETCHER_ENABLED;
  }
}
