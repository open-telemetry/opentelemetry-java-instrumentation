/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.lettuce.v5_1;

import io.lettuce.core.RedisURI;
import io.lettuce.core.resource.ClientResources;
import io.lettuce.core.tracing.Tracing;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.RedisCommandSanitizer;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.RedisServerTarget;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;

/** Entrypoint for instrumenting Lettuce or clients. */
public final class LettuceTelemetry {
  public static final String INSTRUMENTATION_NAME = "io.opentelemetry.lettuce-5.1";

  private final Instrumenter<LettuceRequest, LettuceResponse> instrumenter;
  private final RedisCommandSanitizer sanitizer;

  /** Returns a new {@link LettuceTelemetry} configured with the given {@link OpenTelemetry}. */
  public static LettuceTelemetry create(OpenTelemetry openTelemetry) {
    return builder(openTelemetry).build();
  }

  /**
   * Returns a new {@link LettuceTelemetryBuilder} configured with the given {@link OpenTelemetry}.
   */
  public static LettuceTelemetryBuilder builder(OpenTelemetry openTelemetry) {
    return new LettuceTelemetryBuilder(openTelemetry);
  }

  LettuceTelemetry(
      Instrumenter<LettuceRequest, LettuceResponse> instrumenter,
      boolean querySanitizationEnabled) {
    this.instrumenter = instrumenter;
    this.sanitizer = RedisCommandSanitizer.create(querySanitizationEnabled);
  }

  /**
   * Returns a new {@link Tracing} without a configured server target, for use with {@link
   * ClientResources.Builder#tracing(Tracing)}. Use this method when the target is unknown or
   * clients share resources across different Redis deployments.
   */
  public Tracing createTracing() {
    return createTracingWithTarget(null);
  }

  /**
   * Returns a new {@link Tracing} using the original configured Redis URI as the server target.
   * Pass the URI used to configure the client, not the URI of a node selected at runtime. Only use
   * this method if all clients sharing the {@link ClientResources} target the same logical Redis
   * deployment. Otherwise, use {@link #createTracing()}.
   */
  public Tracing createTracing(RedisURI configuredUri) {
    List<RedisURI> sentinels = configuredUri.getSentinels();
    RedisServerTarget target;
    if (sentinels.isEmpty()) {
      target = RedisServerTarget.ofEndpoint(endpoint(configuredUri));
    } else {
      List<String> endpoints = new ArrayList<>(sentinels.size());
      for (RedisURI sentinel : sentinels) {
        endpoints.add(endpoint(sentinel));
      }
      target =
          RedisServerTarget.ofUnorderedEndpointsAndLogicalName(
              endpoints, configuredUri.getSentinelMasterId());
    }
    return createTracingWithTarget(target);
  }

  /**
   * Returns a new {@link Tracing} using the complete list of configured Redis Cluster seed URIs as
   * the server target. Pass the original seeds, not discovered nodes. Only use this method if all
   * clients sharing the {@link ClientResources} target the same cluster. Otherwise, use {@link
   * #createTracing()}.
   */
  public Tracing createTracing(Iterable<RedisURI> configuredSeedUris) {
    List<String> endpoints = new ArrayList<>();
    for (RedisURI seed : configuredSeedUris) {
      endpoints.add(seed.getSentinels().isEmpty() ? endpoint(seed) : "");
    }
    return createTracingWithTarget(RedisServerTarget.ofEndpoints(endpoints));
  }

  private static String endpoint(RedisURI uri) {
    String socket = uri.getSocket();
    if (socket != null) {
      return socket.startsWith("/") ? socket : "";
    }
    return RedisServerTarget.endpoint(uri.getHost(), uri.getPort());
  }

  private Tracing createTracingWithTarget(@Nullable RedisServerTarget target) {
    return new OpenTelemetryTracing(instrumenter, sanitizer, target);
  }
}
