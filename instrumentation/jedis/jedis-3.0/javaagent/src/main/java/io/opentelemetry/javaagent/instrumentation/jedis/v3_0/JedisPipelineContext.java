/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v3_0;

import static io.opentelemetry.javaagent.instrumentation.jedis.v3_0.JedisSingletons.transactionFramingSuppression;
import static java.util.Collections.emptyList;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import redis.clients.jedis.Pipeline;
import redis.clients.jedis.PipelineBase;
import redis.clients.jedis.Transaction;

public final class JedisPipelineContext {
  private static final ScopedThreadValue<PipelineBase> currentPipeline = new ScopedThreadValue<>();
  private static final VirtualField<PipelineBase, List<JedisRequest>> CAPTURED_REQUESTS =
      VirtualField.find(PipelineBase.class, List.class);

  @Nullable
  public static PipelineBase enter(PipelineBase pipeline) {
    // Pipeline aggregates at sync() and Transaction at exec(). Mask any outer pipeline while
    // queuing on a subtype that is not aggregated (for example, ShardedJedisPipeline).
    return currentPipeline.set(
        pipeline instanceof Pipeline || pipeline instanceof Transaction ? pipeline : null);
  }

  public static void exit(@Nullable PipelineBase previous) {
    currentPipeline.restore(previous);
  }

  public static boolean inTransactionFraming() {
    return transactionFramingSuppression().isActive();
  }

  public static boolean capture(JedisRequest request) {
    PipelineBase pipeline = currentPipeline.get();
    if (pipeline == null) {
      return false;
    }
    List<JedisRequest> requests = CAPTURED_REQUESTS.get(pipeline);
    if (requests == null) {
      requests = new ArrayList<>();
      CAPTURED_REQUESTS.set(pipeline, requests);
    }
    requests.add(request);
    return true;
  }

  public static List<JedisRequest> getAndClearCapturedRequests(PipelineBase pipeline) {
    List<JedisRequest> requests = CAPTURED_REQUESTS.get(pipeline);
    CAPTURED_REQUESTS.set(pipeline, null);
    return requests != null ? requests : emptyList();
  }

  private JedisPipelineContext() {}
}
