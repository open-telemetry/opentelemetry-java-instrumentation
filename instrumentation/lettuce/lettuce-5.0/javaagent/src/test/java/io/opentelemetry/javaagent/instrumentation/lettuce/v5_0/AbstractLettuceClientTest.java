/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.lettuce.v5_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.concurrent.TimeUnit.SECONDS;

import io.lettuce.core.ClientOptions;
import io.lettuce.core.RedisClient;
import io.lettuce.core.api.StatefulRedisConnection;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.function.BiConsumer;
import java.util.regex.Pattern;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class AbstractLettuceClientTest {

  protected static final Logger logger = LoggerFactory.getLogger(AbstractLettuceClientTest.class);

  @RegisterExtension
  protected static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  protected static final int DB_INDEX = 0;

  // Disable autoreconnect so we do not get stray traces popping up on server shutdown
  protected static final ClientOptions CLIENT_OPTIONS =
      ClientOptions.builder().autoReconnect(false).build();

  static final DockerImageName CONTAINER_IMAGE = DockerImageName.parse("redis:6.2.3-alpine");

  protected final GenericContainer<?> redisServer =
      new GenericContainer<>(CONTAINER_IMAGE)
          .withExposedPorts(6379)
          .withLogConsumer(new Slf4jLogConsumer(logger))
          .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*", 1));

  protected RedisClient redisClient;

  protected StatefulRedisConnection<String, String> connection;

  protected String ip;

  protected String host;

  protected int port;

  protected String embeddedDbUri;

  protected static boolean connectionTelemetryEnabled() {
    return Boolean.getBoolean("otel.instrumentation.lettuce.connection-telemetry.enabled");
  }

  protected String expectedConnectionRefusedMessagePattern(int port) {
    String windowsGetsockopt = OS.WINDOWS.isCurrentOs() ? "getsockopt: " : "";
    String address = windowsGetsockopt + host + "/" + ip + ":" + port;
    return "Connection refused(?: \\(connect failed\\))?: " + Pattern.quote(address);
  }

  protected void withIsolatedContainer(
      BiConsumer<StatefulRedisConnection<String, String>, Integer> action) {
    GenericContainer<?> server =
        new GenericContainer<>(CONTAINER_IMAGE)
            .withExposedPorts(6379)
            .withLogConsumer(new Slf4jLogConsumer(logger))
            .waitingFor(Wait.forLogMessage(".*Ready to accept connections.*", 1));
    server.start();
    cleanup.deferCleanup(server::stop);

    int containerPort = server.getMappedPort(6379);

    RedisClient client =
        RedisClient.create("redis://" + host + ":" + containerPort + "/" + DB_INDEX);
    cleanup.deferCleanup(client::shutdown);
    client.setOptions(CLIENT_OPTIONS);

    StatefulRedisConnection<String, String> statefulConnection = client.connect();
    cleanup.deferCleanup(statefulConnection);

    if (connectionTelemetryEnabled()) {
      testing.waitForTraces(1);
    }
    testing.clearData();

    action.accept(statefulConnection, containerPort);
  }

  static void assertErrorTypeMetric(String instrumentationName, String errorType, long count) {
    testing.waitAndAssertMetrics(
        instrumentationName,
        metrics ->
            metrics
                .hasName("db.client.operation.duration")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(count)
                        .hasAttributesSatisfying(attributes ->
                            assertThat(attributes.get(ERROR_TYPE)).isEqualTo(errorType))));
  }

  static void shutdown(RedisClient redisClient) {
    // using shutdownAsync instead of redisClient.shutdown() because there is a bug in the redis
    // client that can cause the shutdown to hang
    try {
      redisClient.shutdownAsync(0, 15, SECONDS).get(15, SECONDS);
    } catch (InterruptedException ignored) {
      Thread.currentThread().interrupt();
    } catch (Exception ignored) {
      // ignore
    }
  }
}
