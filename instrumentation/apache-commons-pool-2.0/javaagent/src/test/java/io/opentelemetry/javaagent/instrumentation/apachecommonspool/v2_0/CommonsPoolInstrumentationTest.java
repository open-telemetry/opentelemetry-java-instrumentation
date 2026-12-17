/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.apachecommonspool.v2_0;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.apachecommonspool.AbstractCommonsPoolInstrumentationTest;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import org.apache.commons.pool2.impl.GenericKeyedObjectPool;
import org.apache.commons.pool2.impl.GenericObjectPool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class CommonsPoolInstrumentationTest extends AbstractCommonsPoolInstrumentationTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Override
  protected InstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected void configure(GenericObjectPool<?> pool, String poolName) {}

  @Override
  protected void configure(GenericKeyedObjectPool<?, ?> pool, String poolName) {}

  @Override
  protected void shutdown(GenericObjectPool<?> pool) {}

  @Override
  protected void shutdown(GenericKeyedObjectPool<?, ?> pool) {}

  @Test
  void shouldNotReportExperimentalMetrics() throws Exception {
    GenericObjectPool<Object> pool = createGenericObjectPool("pool", false);
    try {
      pool.addObject();

      assertThat(testing.metrics())
          .noneMatch(metric -> metric.getName().startsWith("apache_commons_pool."));
    } finally {
      pool.close();
    }
  }

  @Test
  void shouldReportMetricsWithDeclarativeConfig() throws Exception {
    GenericObjectPool<Object> pool = createGenericObjectPool("pool", false);
    try {
      pool.addObject();

      assertObjectCountPoolNames("pool");
    } finally {
      pool.close();
    }
  }

  @Test
  void shouldUseJmxNamePrefix() throws Exception {
    GenericObjectPool<Object> pool = createGenericObjectPool("customPool", false);
    Object borrowed = null;
    try {
      borrowed = pool.borrowObject();

      assertObjectCountPoolNames("customPool");
    } finally {
      if (borrowed != null) {
        pool.returnObject(borrowed);
      }
      pool.close();
    }

    assertNoMetrics();
  }

  @Test
  void shouldUseUnknownWhenJmxNamePrefixIsNull() throws Exception {
    GenericObjectPool<Object> pool = createGenericObjectPool(null, false);
    Object borrowed = null;
    try {
      borrowed = pool.borrowObject();

      assertObjectCountPoolNames("unknown");
    } finally {
      if (borrowed != null) {
        pool.returnObject(borrowed);
      }
      pool.close();
    }

    assertNoMetrics();
  }

  @Test
  void shouldUseUnknownWhenJmxNamePrefixIsEmpty() throws Exception {
    GenericObjectPool<Object> pool = createGenericObjectPool("", false);
    Object borrowed = null;
    try {
      borrowed = pool.borrowObject();

      assertObjectCountPoolNames("unknown");
    } finally {
      if (borrowed != null) {
        pool.returnObject(borrowed);
      }
      pool.close();
    }

    assertNoMetrics();
  }
}
