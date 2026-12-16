/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.Attributes;
import java.util.LinkedHashMap;
import java.util.Map;
import org.apache.kafka.common.MetricName;
import org.apache.kafka.common.metrics.KafkaMetric;
import org.apache.kafka.common.metrics.Measurable;
import org.junit.jupiter.api.Test;

class KafkaMetricRegistryTest {

  @Test
  void normalizesKafkaTagAttributeKeysAndPreservesKafkaMetricTags() throws Exception {
    Map<String, String> tags = new LinkedHashMap<>();
    tags.put("client-id", "client");
    tags.put("node-id", "node");
    tags.put("custom-tag-name", "custom");
    tags.put("topic", "test-topic");
    tags.put("partition", "0");
    MetricName name = new MetricName("request-rate", "producer-metrics", "", tags);
    KafkaMetric metric = mock(KafkaMetric.class);
    when(metric.metricName()).thenReturn(name);
    when(metric.measurable()).thenReturn(mock(Measurable.class));

    RegisteredObservable observable =
        KafkaMetricRegistry.getRegisteredObservable(
            OpenTelemetry.noop().getMeter("test"), metric, () -> null);

    assertThat(observable).isNotNull();
    try (AutoCloseable ignored = observable.getObservable()) {
      assertThat(observable.getAttributes())
          .isEqualTo(
              Attributes.builder()
                  .put("client_id", "client")
                  .put("node_id", "node")
                  .put("custom_tag_name", "custom")
                  .put("topic", "test-topic")
                  .put("partition", "0")
                  .build());
      assertThat(observable.getKafkaMetricName().tags()).containsExactlyInAnyOrderEntriesOf(tags);
    }
  }
}
