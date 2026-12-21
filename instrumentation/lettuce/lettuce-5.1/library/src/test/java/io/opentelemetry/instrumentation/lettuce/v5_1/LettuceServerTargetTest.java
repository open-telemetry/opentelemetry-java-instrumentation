/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.lettuce.v5_1;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.REDIS;
import static java.util.Arrays.asList;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.lettuce.core.RedisURI;
import io.lettuce.core.tracing.Tracer;
import io.lettuce.core.tracing.Tracing;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.function.Function;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class LettuceServerTargetTest {

  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  @ParameterizedTest
  @MethodSource("serverTargets")
  void reportsConfiguredTargetSeparatelyFromPeer(
      Function<LettuceTelemetry, Tracing> createTracing,
      String spanName,
      @Nullable String serverAddress,
      @Nullable Long serverPort)
      throws UnknownHostException, ReflectiveOperationException {
    Tracing tracing = createTracing.apply(LettuceTelemetry.create(testing.getOpenTelemetry()));
    InetSocketAddress peer =
        new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), 6379);

    Tracer.Span commandSpan =
        tracing
            .getTracerProvider()
            .getTracer()
            .nextSpan()
            .name("GET")
            .remoteEndpoint(tracing.createEndpoint(peer));
    // Both callback variants use this method, but newer Lettuce no longer exposes it on Span.
    Method start = commandSpan.getClass().getDeclaredMethod("start");
    start.setAccessible(true);
    start.invoke(commandSpan);
    commandSpan.finish();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(spanName)
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, REDIS),
                    equalTo(DB_OPERATION_NAME, "GET"),
                    equalTo(DB_QUERY_TEXT, "GET"),
                    equalTo(SERVER_ADDRESS, serverAddress),
                    equalTo(SERVER_PORT, serverPort),
                    equalTo(NETWORK_PEER_ADDRESS, "127.0.0.1"),
                    equalTo(NETWORK_PEER_PORT, 6379))));
    testing.waitAndAssertMetrics(
        LettuceTelemetry.INSTRUMENTATION_NAME,
        "db.client.operation.duration",
        metrics ->
            metrics.satisfiesExactly(metric ->
                assertThat(metric)
                    .hasHistogramSatisfying(histogram ->
                        histogram.hasPointsSatisfying(point ->
                            point
                                .hasCount(1)
                                .hasAttributesSatisfyingExactly(
                                    equalTo(DB_SYSTEM_NAME, REDIS),
                                    equalTo(DB_OPERATION_NAME, "GET"),
                                    equalTo(SERVER_ADDRESS, serverAddress),
                                    equalTo(SERVER_PORT, serverPort),
                                    equalTo(NETWORK_PEER_ADDRESS, "127.0.0.1"),
                                    equalTo(NETWORK_PEER_PORT, 6379))))));
  }

  private static Stream<Arguments> serverTargets() {
    return Stream.of(
        target("no configured target", LettuceTelemetry::createTracing, "GET", null, null),
        target(
            "default Redis port",
            telemetry ->
                telemetry.createTracing(RedisURI.create("rediss://secret@redis.example:6379/2")),
            "GET redis.example",
            "redis.example",
            null),
        target(
            "non-default Redis port",
            telemetry -> telemetry.createTracing(RedisURI.create("redis://redis.example:6380")),
            "GET redis.example:6380",
            "redis.example",
            6380L),
        target(
            "cluster seeds",
            telemetry ->
                telemetry.createTracing(
                    asList(
                        RedisURI.create("redis://seed-a.example:6379"),
                        RedisURI.create("redis://seed-b.example:6380"))),
            "GET seed-a.example:6379,seed-b.example:6380",
            "seed-a.example:6379,seed-b.example:6380",
            null),
        target(
            "unrepresentable cluster seed",
            telemetry ->
                telemetry.createTracing(
                    asList(RedisURI.create("redis://seed-a.example"), new RedisURI())),
            "GET",
            null,
            null),
        target(
            "Sentinel",
            telemetry ->
                telemetry.createTracing(
                    RedisURI.create("redis-sentinel://secret@sentinel.example:26379#primary")),
            "GET sentinel.example:26379/primary",
            "sentinel.example:26379/primary",
            null),
        target(
            "absolute Unix socket",
            telemetry -> telemetry.createTracing(RedisURI.create("redis-socket:///run/redis.sock")),
            "GET /run/redis.sock",
            "/run/redis.sock",
            null),
        target(
            "relative Unix socket",
            telemetry -> telemetry.createTracing(RedisURI.Builder.socket("run/redis.sock").build()),
            "GET",
            null,
            null));
  }

  private static Arguments target(
      String description,
      Function<LettuceTelemetry, Tracing> createTracing,
      String spanName,
      @Nullable String serverAddress,
      @Nullable Long serverPort) {
    return argumentSet(description, createTracing, spanName, serverAddress, serverPort);
  }
}
