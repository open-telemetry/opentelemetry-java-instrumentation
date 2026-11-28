/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.apacheelasticjob.v3_0;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import java.util.List;
import org.apache.shardingsphere.elasticjob.api.ShardingContext;
import org.apache.shardingsphere.elasticjob.dataflow.job.DataflowJob;

class TestDataflowJob implements DataflowJob<String> {

  @Override
  public List<String> fetchData(ShardingContext context) {
    // Simulate fetching data based on sharding item
    switch (context.getShardingItem()) {
      case 0:
        return unmodifiableList(asList("data-0-1", "data-0-2"));
      case 1:
        return unmodifiableList(asList("data-1-1", "data-1-2"));
      default:
        return unmodifiableList(asList("data-default"));
    }
  }

  @Override
  public void processData(ShardingContext shardingContext, List<String> data) {
    // Simulate processing
    try {
      Thread.sleep(100);
    } catch (InterruptedException ignored) {
      Thread.currentThread().interrupt();
    }
  }
}
