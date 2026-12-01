/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.apachecommonspool.v2_0;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.apache.commons.pool2.BasePooledObjectFactory;
import org.apache.commons.pool2.PooledObject;
import org.apache.commons.pool2.impl.DefaultPooledObject;
import org.apache.commons.pool2.impl.GenericObjectPool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class DefaultEnablementTest {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.apache-commons-pool-2.0";
  private static final boolean INSTRUMENTATION_ENABLED =
      Boolean.getBoolean("otel.instrumentation.apache-commons-pool.enabled");

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void defaultEnablement() throws Exception {
    try (GenericObjectPool<Object> pool = new GenericObjectPool<>(new TestObjectFactory())) {
      testing.runWithSpan(
          "parent",
          () -> {
            Object borrowed = pool.borrowObject();
            pool.returnObject(borrowed);
          });
      assertThat(pool.getNumIdle()).isEqualTo(1);

      testing.waitAndAssertTraces(
          trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("parent")));

      if (INSTRUMENTATION_ENABLED) {
        testing.waitAndAssertMetrics(
            INSTRUMENTATION_NAME,
            "apache_commons_pool.object.count",
            metrics -> metrics.isNotEmpty());
      } else {
        assertThat(testing.metrics())
            .noneMatch(metric ->
                metric.getInstrumentationScopeInfo().getName().equals(INSTRUMENTATION_NAME));
      }
    }
  }

  private static class TestObjectFactory extends BasePooledObjectFactory<Object> {

    @Override
    public Object create() {
      return new Object();
    }

    @Override
    public PooledObject<Object> wrap(Object object) {
      return new DefaultPooledObject<>(object);
    }
  }
}
