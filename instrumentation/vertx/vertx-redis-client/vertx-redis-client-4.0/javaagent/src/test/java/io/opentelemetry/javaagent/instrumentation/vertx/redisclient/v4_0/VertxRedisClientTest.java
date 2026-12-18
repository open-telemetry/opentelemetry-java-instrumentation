/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.redisclient.v4_0;

import static io.opentelemetry.instrumentation.testing.junit.db.DbClientMetricsTestUtil.assertDurationMetric;
import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_BATCH_SIZE;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.REDIS;
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;
import static java.util.Arrays.asList;
import static java.util.Collections.emptyList;
import static java.util.Collections.nCopies;
import static java.util.Collections.singletonList;
import static java.util.concurrent.TimeUnit.SECONDS;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.AttributeAssertion;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.redis.client.Command;
import io.vertx.redis.client.Redis;
import io.vertx.redis.client.RedisAPI;
import io.vertx.redis.client.RedisClientType;
import io.vertx.redis.client.RedisConnection;
import io.vertx.redis.client.RedisOptions;
import io.vertx.redis.client.Request;
import io.vertx.redis.client.Response;
import io.vertx.redis.client.impl.types.ErrorType;
import java.net.InetAddress;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.testcontainers.containers.GenericContainer;

@SuppressWarnings("deprecation") // using deprecated semconv
class VertxRedisClientTest {
  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.vertx-redis-client-4.0";
  // Newer Vert.x versions resolve Command.create("sEt") to the built-in lowercase command.
  private static final String MIXED_CASE_SET_OPERATION = testLatestDeps() ? "set" : "sEt";

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension
  private static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static final GenericContainer<?> redisServer =
      new GenericContainer<>("redis:6.2.3-alpine").withExposedPorts(6379);
  private static String host;
  private static String ip;
  private static int port;
  private static Vertx vertx;
  private static Redis client;
  private static RedisConnection connection;
  private static RedisAPI redis;
  private static Redis defaultDbClient;
  private static RedisAPI defaultDbRedis;

  @BeforeAll
  static void setup() throws Exception {
    redisServer.start();
    cleanup.deferAfterAll(redisServer::stop);

    host = redisServer.getHost();
    ip = InetAddress.getByName(host).getHostAddress();
    port = redisServer.getMappedPort(6379);

    vertx = Vertx.vertx();
    cleanup.deferAfterAll(vertx::close);
    client = Redis.createClient(vertx, "redis://" + host + ":" + port + "/1");
    cleanup.deferAfterAll(client::close);
    connection = client.connect().toCompletionStage().toCompletableFuture().get(30, SECONDS);
    redis = RedisAPI.api(connection);
    cleanup.deferAfterAll(redis::close);

    // a connection string without a database index connects to the default database 0
    defaultDbClient = Redis.createClient(vertx, "redis://" + host + ":" + port);
    cleanup.deferAfterAll(defaultDbClient::close);
    RedisConnection defaultDbConnection =
        defaultDbClient.connect().toCompletionStage().toCompletableFuture().get(30, SECONDS);
    defaultDbRedis = RedisAPI.api(defaultDbConnection);
    cleanup.deferAfterAll(defaultDbRedis::close);
  }

  @Test
  void setCommand() throws Exception {
    redis.set(asList("foo", "bar")).toCompletionStage().toCompletableFuture().get(30, SECONDS);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("set " + host + ":" + port)
                .hasKind(SpanKind.CLIENT)
                .hasAttributesSatisfyingExactly(redisSpanAttributes("set", "set foo ?"))));

    assertDurationMetric(
        testing,
        INSTRUMENTATION_NAME,
        DB_SYSTEM_NAME,
        DB_OPERATION_NAME,
        DB_NAMESPACE,
        SERVER_ADDRESS,
        SERVER_PORT,
        NETWORK_PEER_ADDRESS,
        NETWORK_PEER_PORT);
  }

  @Test
  void mixedCaseCommand() throws Exception {
    Response response =
        connection
            .send(Request.cmd(Command.create("sEt")).arg("foo").arg("bar"))
            .toCompletionStage()
            .toCompletableFuture()
            .get(30, SECONDS);

    assertThat(response.toString()).isEqualTo("OK");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(MIXED_CASE_SET_OPERATION + " " + host + ":" + port)
                .hasKind(SpanKind.CLIENT)
                .hasAttributesSatisfyingExactly(
                    redisSpanAttributes(
                        MIXED_CASE_SET_OPERATION, MIXED_CASE_SET_OPERATION + " foo ?"))));
  }

  @Test
  void setCommandOnDefaultDatabase() throws Exception {
    defaultDbRedis
        .set(asList("foo", "bar"))
        .toCompletionStage()
        .toCompletableFuture()
        .get(30, SECONDS);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("set " + host + ":" + port)
                .hasKind(SpanKind.CLIENT)
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, REDIS),
                    equalTo(DB_QUERY_TEXT, "set foo ?"),
                    equalTo(DB_OPERATION_NAME, "set"),
                    equalTo(DB_NAMESPACE, "0"),
                    equalTo(SERVER_ADDRESS, host),
                    equalTo(SERVER_PORT, port),
                    equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()),
                    equalTo(NETWORK_PEER_PORT, port),
                    equalTo(NETWORK_PEER_ADDRESS, ip))));

    assertDurationMetric(
        testing,
        INSTRUMENTATION_NAME,
        DB_SYSTEM_NAME,
        DB_OPERATION_NAME,
        DB_NAMESPACE,
        SERVER_ADDRESS,
        SERVER_PORT,
        NETWORK_PEER_ADDRESS,
        NETWORK_PEER_PORT);
  }

  @Test
  void getCommand() throws Exception {
    redis.set(asList("foo", "bar")).toCompletionStage().toCompletableFuture().get(30, SECONDS);
    String value =
        redis.get("foo").toCompletionStage().toCompletableFuture().get(30, SECONDS).toString();

    assertThat(value).isEqualTo("bar");

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("set " + host + ":" + port)
                    .hasKind(SpanKind.CLIENT)
                    .hasAttributesSatisfyingExactly(redisSpanAttributes("set", "set foo ?"))),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("get " + host + ":" + port)
                    .hasKind(SpanKind.CLIENT)
                    .hasAttributesSatisfyingExactly(redisSpanAttributes("get", "get foo"))));
  }

  @Test
  void singleCommandServerError() throws Exception {
    redis
        .lpush(asList("wrong-type", "value"))
        .toCompletionStage()
        .toCompletableFuture()
        .get(30, SECONDS);
    testing.waitForTraces(1);
    testing.clearData();

    Object result =
        connection
            .send(Request.cmd(Command.GET).arg("wrong-type"))
            .toCompletionStage()
            .toCompletableFuture()
            .handle((response, error) -> error == null ? response : error)
            .get(30, SECONDS);

    assertThat(result).isInstanceOf(ErrorType.class);
    assertErrorTypeTelemetry("WRONGTYPE", "WRONGTYPE", "get", "get wrong-type", null);
  }

  @Test
  void batchCommandServerError() throws Exception {
    redis
        .lpush(asList("batch-wrong-type", "value"))
        .toCompletionStage()
        .toCompletableFuture()
        .get(30, SECONDS);
    testing.waitForTraces(1);
    testing.clearData();

    Object result =
        connection
            .batch(
                asList(
                    Request.cmd(Command.GET).arg("batch-wrong-type"),
                    Request.cmd(Command.GET).arg("batch-wrong-type")))
            .toCompletionStage()
            .toCompletableFuture()
            .handle((response, error) -> error == null ? response : error)
            .get(30, SECONDS);

    assertThat(result).isInstanceOf(ErrorType.class);
    assertErrorTypeTelemetry(
        testLatestDeps() ? ErrorType.class.getName() : "WRONGTYPE",
        testLatestDeps() ? null : "WRONGTYPE",
        "PIPELINE get",
        "get batch-wrong-type; get batch-wrong-type",
        2L);
  }

  @ParameterizedTest
  @MethodSource("serverErrorReplyPrefixCases")
  void serverErrorReplyPrefixes(String reply, String expectedErrorType, String expectedStatusCode)
      throws Exception {
    Object result =
        connection
            .send(
                Request.cmd(Command.EVAL)
                    .arg("return redis.error_reply(ARGV[1])")
                    .arg("0")
                    .arg(reply))
            .toCompletionStage()
            .toCompletableFuture()
            .handle((response, error) -> error == null ? response : error)
            .get(30, SECONDS);

    assertThat(result).isInstanceOf(ErrorType.class);
    assertErrorTypeTelemetry(expectedErrorType, expectedStatusCode, "eval", "eval ? 0 ?", null);
  }

  private static Stream<Arguments> serverErrorReplyPrefixCases() {
    return Stream.of(
        argumentSet("customPrefix", "Custom.Code! detail", "Custom.Code!", "Custom.Code!"),
        argumentSet("lowercasePrefix", "lowercase detail", "lowercase", "lowercase"),
        argumentSet("prefixOnly", "PrefixOnly", "PrefixOnly", "PrefixOnly"),
        argumentSet("blankPrefix", " ", ErrorType.class.getName(), null));
  }

  private static void assertErrorTypeTelemetry(
      String expectedErrorType,
      String expectedStatusCode,
      String operationName,
      String queryText,
      Long batchSize) {
    AttributeAssertion[] operationAttributes =
        redisSpanAttributes(operationName, queryText, batchSize);
    AttributeAssertion[] attributes =
        Arrays.copyOf(operationAttributes, operationAttributes.length + 2);
    attributes[attributes.length - 2] = equalTo(DB_RESPONSE_STATUS_CODE, expectedStatusCode);
    attributes[attributes.length - 1] = equalTo(ERROR_TYPE, expectedErrorType);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(operationName + " " + host + ":" + port)
                .hasKind(SpanKind.CLIENT)
                .hasAttributesSatisfyingExactly(attributes)));
    testing.waitAndAssertMetrics(
        INSTRUMENTATION_NAME,
        metrics ->
            metrics
                .hasName("db.client.operation.duration")
                .hasHistogramPointsSatisfying(point ->
                    point.hasAttributesSatisfying(equalTo(ERROR_TYPE, expectedErrorType))));
  }

  @Test
  void getCommandWithParent() throws Exception {
    redis.set(asList("foo", "bar")).toCompletionStage().toCompletableFuture().get(30, SECONDS);

    CompletableFuture<String> future = new CompletableFuture<>();
    CompletableFuture<String> result =
        future.whenComplete((value, throwable) -> testing.runWithSpan("callback", () -> {}));

    testing.runWithSpan(
        "parent",
        () ->
            redis
                .get("foo")
                .toCompletionStage()
                .toCompletableFuture()
                .whenComplete((response, throwable) -> {
                  if (throwable == null) {
                    future.complete(response.toString());
                  } else {
                    future.completeExceptionally(throwable);
                  }
                }));

    String value = result.get(30, SECONDS);
    assertThat(value).isEqualTo("bar");

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("set " + host + ":" + port)
                    .hasKind(SpanKind.CLIENT)
                    .hasAttributesSatisfyingExactly(redisSpanAttributes("set", "set foo ?"))),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasKind(SpanKind.INTERNAL),
                span ->
                    span.hasName("get " + host + ":" + port)
                        .hasKind(SpanKind.CLIENT)
                        .hasParent(trace.getSpan(0))
                        .hasAttributesSatisfyingExactly(redisSpanAttributes("get", "get foo")),
                span ->
                    span.hasName("callback")
                        .hasKind(SpanKind.INTERNAL)
                        .hasParent(trace.getSpan(0))));
  }

  @Test
  void commandWithNoArguments() throws Exception {
    redis.set(asList("foo", "bar")).toCompletionStage().toCompletableFuture().get(30, SECONDS);

    String value =
        redis.randomkey().toCompletionStage().toCompletableFuture().get(30, SECONDS).toString();

    assertThat(value).isEqualTo("foo");

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("set " + host + ":" + port)
                    .hasKind(SpanKind.CLIENT)
                    .hasAttributesSatisfyingExactly(redisSpanAttributes("set", "set foo ?"))),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("randomkey " + host + ":" + port)
                    .hasKind(SpanKind.CLIENT)
                    .hasAttributesSatisfyingExactly(
                        redisSpanAttributes("randomkey", "randomkey"))));
  }

  @Test
  void emptyBatch() throws Exception {
    Future<List<Response>> future = connection.batch(emptyList());

    if (isVertx40x() && !future.isComplete()) {
      // Vert.x 4.0.x never completes an empty batch. Complete it only to clean up the test.
      assertThat(
              future
                  .getClass()
                  .getMethod("tryComplete", Object.class)
                  .invoke(future, (Object) null))
          .isEqualTo(true);
    } else {
      assertThat(future.toCompletionStage().toCompletableFuture().get(30, SECONDS)).isEmpty();
    }

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("PIPELINE " + host + ":" + port)
                .hasKind(SpanKind.CLIENT)
                .hasAttributesSatisfyingExactly(redisSpanAttributes("PIPELINE", "", 0L))));
  }

  private static boolean isVertx40x() {
    try {
      return Class.forName(
                  "io.vertx.redis.client.impl.RedisConnectionManager$RedisConnectionProvider")
              .getDeclaredMethod("init", RedisConnection.class)
          != null;
    } catch (ReflectiveOperationException ignored) {
      return false;
    }
  }

  @Test
  void concurrentClientsKeepDistinctConfiguredTargets() throws Exception {
    String secondHost = host.toUpperCase(Locale.ROOT);
    assumeTrue(!secondHost.equals(host));

    Redis firstClient = Redis.createClient(vertx, "redis://" + host + ":" + port);
    cleanup.deferCleanup(firstClient::close);
    Redis secondClient = Redis.createClient(vertx, "redis://" + secondHost + ":" + port);
    cleanup.deferCleanup(secondClient::close);

    CompletableFuture<?> first =
        firstClient
            .send(Request.cmd(Command.SET).arg("first-client").arg("value"))
            .toCompletionStage()
            .toCompletableFuture();
    CompletableFuture<?> second =
        secondClient
            .send(Request.cmd(Command.SET).arg("second-client").arg("value"))
            .toCompletionStage()
            .toCompletableFuture();
    CompletableFuture.allOf(first, second).get(30, SECONDS);

    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() -> {
          List<SpanData> spans =
              testing.spans().stream()
                  .filter(span -> span.getName().startsWith("set "))
                  .collect(toList());
          assertThat(spans)
              .extracting(span -> span.getAttributes().get(SERVER_ADDRESS))
              .containsExactlyInAnyOrder(host, secondHost);
          assertThat(spans)
              .allSatisfy(span -> {
                assertThat(span.getAttributes().get(NETWORK_PEER_ADDRESS)).isEqualTo(ip);
                assertThat(span.getAttributes().get(NETWORK_PEER_PORT))
                    .isEqualTo(Long.valueOf(port));
              });
        });
  }

  @Test
  void dynamicOptionsSupplierOmitsConfiguredTarget() throws ReflectiveOperationException {
    assumeTrue(hasDynamicOptionsSupplier());

    Class<?> connectOptionsClass =
        Class.forName("io.vertx.redis.client.RedisStandaloneConnectOptions");
    Object connectOptions = connectOptionsClass.getConstructor().newInstance();
    connectOptionsClass
        .getMethod("setConnectionString", String.class)
        .invoke(connectOptions, "redis://" + host + ":" + port);
    Supplier<Future<?>> optionsSupplier = () -> Future.succeededFuture(connectOptions);
    Redis dynamicClient =
        (Redis)
            Redis.class
                .getMethod(
                    "createStandaloneClient", Vertx.class, RedisOptions.class, Supplier.class)
                .invoke(null, vertx, new RedisOptions(), optionsSupplier);
    cleanup.deferCleanup(() ->
        ((Future<?>) Redis.class.getMethod("close").invoke(dynamicClient))
            .toCompletionStage()
            .toCompletableFuture()
            .join());

    dynamicClient
        .send(Request.cmd(Command.SET).arg("dynamic-options").arg("value"))
        .toCompletionStage()
        .toCompletableFuture()
        .join();

    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() -> {
          List<SpanData> spans =
              testing.spans().stream()
                  .filter(span -> span.getName().startsWith("set"))
                  .collect(toList());
          assertThat(spans).hasSize(1);
          assertThat(spans.get(0).getAttributes().get(SERVER_ADDRESS)).isEqualTo(null);
          assertThat(spans.get(0).getAttributes().get(SERVER_PORT)).isEqualTo(null);
          assertThat(spans.get(0).getAttributes().get(NETWORK_PEER_ADDRESS)).isEqualTo(ip);
          assertThat(spans.get(0).getAttributes().get(NETWORK_PEER_PORT))
              .isEqualTo(Long.valueOf(port));
        });
  }

  @Test
  void staticReplicationPreservesConfiguredEndpointOrder() throws ReflectiveOperationException {

    assumeTrue(hasStaticReplicationTopology());

    RedisOptions options =
        new RedisOptions()
            .addConnectionString("redis://" + host + ":" + port)
            .addConnectionString("redis://" + host.toUpperCase(Locale.ROOT) + ":" + port);
    RedisOptions.class
        .getMethod("setType", RedisClientType.class)
        .invoke(options, RedisClientType.class.getField("REPLICATION").get(null));
    Class<?> topologyClass = Class.forName("io.vertx.redis.client.RedisTopology");
    RedisOptions.class
        .getMethod("setTopology", topologyClass)
        .invoke(options, topologyClass.getField("STATIC").get(null));
    Redis replicationClient = Redis.createClient(vertx, options);
    cleanup.deferCleanup(() ->
        ((Future<?>) Redis.class.getMethod("close").invoke(replicationClient))
            .toCompletionStage()
            .toCompletableFuture()
            .join());

    replicationClient
        .send(Request.cmd(Command.SET).arg("replication-target").arg("value"))
        .toCompletionStage()
        .toCompletableFuture()
        .join();

    String configuredTarget = host + ":" + port + "," + host.toUpperCase(Locale.ROOT) + ":" + port;
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(() -> {
          List<SpanData> spans =
              testing.spans().stream()
                  .filter(span -> span.getName().equals("set " + configuredTarget))
                  .collect(toList());
          assertThat(spans).hasSize(1);
          assertThat(spans.get(0).getAttributes().get(SERVER_ADDRESS)).isEqualTo(configuredTarget);
          assertThat(spans.get(0).getAttributes().get(SERVER_PORT)).isNull();
          assertThat(spans.get(0).getAttributes().get(NETWORK_PEER_ADDRESS)).isEqualTo(ip);
          assertThat(spans.get(0).getAttributes().get(NETWORK_PEER_PORT))
              .isEqualTo(Long.valueOf(port));
        });
  }

  private static boolean hasDynamicOptionsSupplier() {
    try {
      Redis.class.getMethod(
          "createStandaloneClient", Vertx.class, RedisOptions.class, Supplier.class);
      return true;
    } catch (NoSuchMethodException ignored) {
      return false;
    }
  }

  private static boolean hasStaticReplicationTopology() {
    try {
      RedisOptions.class.getMethod(
          "setTopology", Class.forName("io.vertx.redis.client.RedisTopology"));
      return true;
    } catch (ReflectiveOperationException ignored) {
      return false;
    }
  }

  @ParameterizedTest
  @MethodSource("batchScenarios")
  void batchCommand(List<Request> requests, String operationName, String queryText, Long batchSize)
      throws Exception {
    connection.batch(requests).toCompletionStage().toCompletableFuture().get(30, SECONDS);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(operationName + " " + host + ":" + port)
                .hasKind(SpanKind.CLIENT)
                .hasAttributesSatisfyingExactly(
                    redisSpanAttributes(operationName, queryText, batchSize))));
  }

  private static Stream<Arguments> batchScenarios() {
    String longBatchKey = String.join("", nCopies(1020, "x"));
    int batchSize = 33;
    int truncatedQueryTextCommandCount = 31;
    // No empty scenario: Vert.x Redis never completes client.batch(emptyList()),
    // and times out before asserting instrumentation.
    return Stream.of(
        argumentSet(
            "singleMixedCase",
            singletonList(Request.cmd(Command.create("sEt")).arg("batch1").arg("v1")),
            MIXED_CASE_SET_OPERATION,
            MIXED_CASE_SET_OPERATION + " batch1 ?",
            null),
        argumentSet(
            "twoSameOperationsWithDifferentCasing",
            asList(
                Request.cmd(Command.create("sEt")).arg("batch1").arg("v1"),
                Request.cmd(Command.SET).arg("batch2").arg("v2")),
            "PIPELINE " + MIXED_CASE_SET_OPERATION,
            MIXED_CASE_SET_OPERATION + " batch1 ?; set batch2 ?",
            2L),
        argumentSet(
            "twoDifferentOperations",
            asList(
                Request.cmd(Command.SET).arg("batch1").arg("v1"),
                Request.cmd(Command.GET).arg("batch1")),
            "PIPELINE",
            "set batch1 ?; get batch1",
            2L),
        argumentSet(
            "truncatedQueryText",
            Stream.generate(() -> Request.cmd(Command.GET).arg(longBatchKey))
                .limit(batchSize)
                .collect(toList()),
            "PIPELINE get",
            String.join("; ", nCopies(truncatedQueryTextCommandCount, "get " + longBatchKey)),
            (long) batchSize));
  }

  private static AttributeAssertion[] redisSpanAttributes(String operationName, String queryText) {
    return redisSpanAttributes(operationName, queryText, null);
  }

  private static AttributeAssertion[] redisSpanAttributes(
      String operationName, String queryText, Long batchSize) {
    return new AttributeAssertion[] {
      equalTo(DB_SYSTEM_NAME, REDIS),
      equalTo(DB_QUERY_TEXT, queryText),
      equalTo(DB_OPERATION_NAME, operationName),
      equalTo(DB_NAMESPACE, "1"),
      equalTo(DB_OPERATION_BATCH_SIZE, batchSize),
      equalTo(SERVER_ADDRESS, host),
      equalTo(SERVER_PORT, port),
      equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()),
      equalTo(NETWORK_PEER_PORT, port),
      equalTo(NETWORK_PEER_ADDRESS, ip)
    };
  }
}
