/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.cassandra.common.v4_0;

import static io.opentelemetry.instrumentation.testing.junit.db.DbClientMetricsTestUtil.assertDurationMetric;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.DbAttributes.DB_COLLECTION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_NAMESPACE;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_BATCH_SIZE;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_SUMMARY;
import static io.opentelemetry.semconv.DbAttributes.DB_QUERY_TEXT;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_TYPE;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.CassandraIncubatingAttributes.CASSANDRA_CONSISTENCY_LEVEL;
import static io.opentelemetry.semconv.incubating.CassandraIncubatingAttributes.CASSANDRA_COORDINATOR_DC;
import static io.opentelemetry.semconv.incubating.CassandraIncubatingAttributes.CASSANDRA_COORDINATOR_ID;
import static io.opentelemetry.semconv.incubating.CassandraIncubatingAttributes.CASSANDRA_PAGE_SIZE;
import static io.opentelemetry.semconv.incubating.CassandraIncubatingAttributes.CASSANDRA_QUERY_IDEMPOTENT;
import static io.opentelemetry.semconv.incubating.CassandraIncubatingAttributes.CASSANDRA_SPECULATIVE_EXECUTION_COUNT;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.CASSANDRA;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import com.datastax.oss.driver.api.core.CqlSession;
import com.datastax.oss.driver.api.core.CqlSessionBuilder;
import com.datastax.oss.driver.api.core.config.DefaultDriverOption;
import com.datastax.oss.driver.api.core.config.DriverConfigLoader;
import com.datastax.oss.driver.api.core.cql.AsyncResultSet;
import com.datastax.oss.driver.api.core.cql.BatchStatement;
import com.datastax.oss.driver.api.core.cql.DefaultBatchType;
import com.datastax.oss.driver.api.core.cql.PreparedStatement;
import com.datastax.oss.driver.api.core.cql.SimpleStatement;
import com.datastax.oss.driver.api.core.servererrors.InvalidQueryException;
import com.datastax.oss.driver.internal.core.config.typesafe.DefaultDriverConfigLoader;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.output.Slf4jLogConsumer;

@SuppressWarnings("deprecation") // using deprecated semconv
public abstract class AbstractCassandraTest {

  private static final Logger logger = LoggerFactory.getLogger(AbstractCassandraTest.class);

  @RegisterExtension
  protected static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static GenericContainer<?> cassandra;

  protected static String cassandraHost;
  protected static String cassandraIp;
  protected static int cassandraPort;

  protected abstract InstrumentationExtension testing();

  protected abstract String getInstrumentationName();

  protected CqlSession wrap(CqlSession session, List<InetSocketAddress> contactPoints) {
    return session;
  }

  @BeforeAll
  static void beforeAll() throws UnknownHostException {
    cassandra =
        new GenericContainer<>("cassandra:4.0")
            .withEnv("JVM_OPTS", "-Xmx128m -Xms128m")
            // speed up single-node startup
            .withEnv(
                "JVM_EXTRA_OPTS",
                "-Dcassandra.skip_wait_for_gossip_to_settle=0 -Dcassandra.initial_token=0")
            .withExposedPorts(9042)
            .withLogConsumer(new Slf4jLogConsumer(logger))
            .withStartupTimeout(Duration.ofMinutes(2));
    cleanup.deferAfterAll(cassandra::stop);
    cassandra.start();

    cassandraHost = cassandra.getHost();
    cassandraIp = InetAddress.getByName(cassandra.getHost()).getHostAddress();
    cassandraPort = cassandra.getMappedPort(9042);
  }

  @Test
  void testMetrics() {
    CqlSession session = getSession(null);
    cleanup.deferCleanup(session);

    session.execute("DROP KEYSPACE IF EXISTS metrics_test");
    session.execute(
        "CREATE KEYSPACE metrics_test WITH REPLICATION = {'class':'SimpleStrategy', 'replication_factor':1}");
    testing().clearData();

    session.execute("CREATE TABLE metrics_test.users ( id UUID PRIMARY KEY, name text )");

    assertDurationMetric(
        testing(),
        getInstrumentationName(),
        DB_SYSTEM_NAME,
        DB_OPERATION_NAME,
        DB_COLLECTION_NAME,
        DB_QUERY_SUMMARY,
        NETWORK_PEER_ADDRESS,
        NETWORK_PEER_PORT,
        SERVER_ADDRESS,
        SERVER_PORT);
  }

  @Test
  void simpleStatementWithValues() {
    CqlSession session = getSession(null);
    cleanup.deferCleanup(session);

    session.execute("DROP KEYSPACE IF EXISTS simple_values_test");
    session.execute(
        "CREATE KEYSPACE simple_values_test WITH REPLICATION = {'class':'SimpleStrategy', 'replication_factor':1}");
    session.execute("CREATE TABLE simple_values_test.users ( name text PRIMARY KEY, age int )");
    testing().clearData();

    session.execute(
        SimpleStatement.newInstance(
            "INSERT INTO simple_values_test.users (name, age) values ('alice', ?)", 1));

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("INSERT simple_values_test.users")
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(
                        satisfies(NETWORK_TYPE, val -> val.isNull()),
                        equalTo(SERVER_ADDRESS, cassandraHost),
                        equalTo(SERVER_PORT, cassandraPort),
                        equalTo(NETWORK_PEER_ADDRESS, cassandraIp),
                        equalTo(NETWORK_PEER_PORT, cassandraPort),
                        equalTo(DB_SYSTEM_NAME, CASSANDRA),
                        equalTo(
                            DB_QUERY_TEXT,
                            "INSERT INTO simple_values_test.users (name, age) values ('alice', ?)"),
                        equalTo(DB_QUERY_SUMMARY, "INSERT simple_values_test.users"),
                        equalTo(DB_OPERATION_NAME, "INSERT"),
                        equalTo(CASSANDRA_CONSISTENCY_LEVEL, "LOCAL_ONE"),
                        equalTo(CASSANDRA_COORDINATOR_DC, "datacenter1"),
                        satisfies(CASSANDRA_COORDINATOR_ID, val -> val.isInstanceOf(String.class)),
                        satisfies(
                            CASSANDRA_QUERY_IDEMPOTENT, val -> val.isInstanceOf(Boolean.class)),
                        equalTo(CASSANDRA_PAGE_SIZE, 5000),
                        equalTo(CASSANDRA_SPECULATIVE_EXECUTION_COUNT, 0),
                        equalTo(DB_COLLECTION_NAME, "simple_values_test.users"))));
  }

  @Test
  void configuredContactPointsAreTheServerTarget() {
    // The second contact point is unreachable on purpose; only its configured value is reported.
    String unreachableContactPoint = "127.0.0.2:9042";
    CqlSession session =
        getSessionWithConfiguredContactPoints(
            asList(
                new InetSocketAddress(cassandraIp, cassandraPort),
                new InetSocketAddress("127.0.0.2", 9042)));
    cleanup.deferCleanup(session);

    session.execute("DROP KEYSPACE IF EXISTS contact_points_test");
    session.execute(
        "CREATE KEYSPACE contact_points_test WITH REPLICATION = {'class':'SimpleStrategy', 'replication_factor':1}");
    session.execute("CREATE TABLE contact_points_test.users ( name text PRIMARY KEY, age int )");
    testing().waitForTraces(3);
    testing().clearData();

    session.execute(
        SimpleStatement.newInstance(
            "INSERT INTO contact_points_test.users (name, age) values ('alice', ?)", 1));

    String configuredTarget = cassandraIp + ":" + cassandraPort + "," + unreachableContactPoint;
    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("INSERT contact_points_test.users")
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(
                        satisfies(NETWORK_TYPE, val -> val.isNull()),
                        equalTo(SERVER_ADDRESS, configuredTarget),
                        equalTo(NETWORK_PEER_ADDRESS, cassandraIp),
                        equalTo(NETWORK_PEER_PORT, cassandraPort),
                        equalTo(DB_SYSTEM_NAME, CASSANDRA),
                        equalTo(
                            DB_QUERY_TEXT,
                            "INSERT INTO contact_points_test.users (name, age) values ('alice', ?)"),
                        equalTo(DB_QUERY_SUMMARY, "INSERT contact_points_test.users"),
                        equalTo(DB_OPERATION_NAME, "INSERT"),
                        equalTo(CASSANDRA_CONSISTENCY_LEVEL, "LOCAL_ONE"),
                        equalTo(CASSANDRA_COORDINATOR_DC, "datacenter1"),
                        satisfies(CASSANDRA_COORDINATOR_ID, val -> val.isInstanceOf(String.class)),
                        satisfies(
                            CASSANDRA_QUERY_IDEMPOTENT, val -> val.isInstanceOf(Boolean.class)),
                        equalTo(CASSANDRA_PAGE_SIZE, 5000),
                        equalTo(CASSANDRA_SPECULATIVE_EXECUTION_COUNT, 0),
                        equalTo(DB_COLLECTION_NAME, "contact_points_test.users"))));
  }

  @Test
  void executeAsyncThrowsSynchronously() {
    CqlSession session = getSession(null);
    cleanup.deferCleanup(session);
    SimpleStatement statement =
        SimpleStatement.newInstance("SELECT * FROM system.local")
            .setExecutionProfileName("missing-profile");

    testing()
        .runWithSpan(
            "parent",
            () -> {
              assertThatThrownBy(() -> session.executeAsync(statement))
                  .isExactlyInstanceOf(IllegalArgumentException.class)
                  .hasMessageContaining("missing-profile");
              testing().runWithSpan("after failure", () -> {});
            });

    String errorType = IllegalArgumentException.class.getName();
    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasNoParent(),
                span ->
                    span.hasName("SELECT system.local")
                        .hasKind(SpanKind.CLIENT)
                        .hasParent(trace.getSpan(0))
                        .hasStatus(StatusData.error())
                        .hasAttribute(ERROR_TYPE, errorType),
                span -> span.hasName("after failure").hasParent(trace.getSpan(0))));
    assertThat(testing().metrics())
        .filteredOn(metric -> metric.getName().equals("db.client.operation.duration"))
        .singleElement()
        .satisfies(metric ->
            assertThat(metric)
                .hasHistogramPointsSatisfying(
                    point -> point.hasCount(1).hasAttribute(ERROR_TYPE, errorType)));
  }

  @Test
  void executeAsyncCompletesExceptionally() {
    CqlSession session = getSession(null);
    cleanup.deferCleanup(session);

    CompletionStage<AsyncResultSet> stage =
        session.executeAsync("SELECT * FROM system.otel_missing");
    assertThatThrownBy(() -> stage.toCompletableFuture().join())
        .isInstanceOf(CompletionException.class)
        .hasCauseInstanceOf(InvalidQueryException.class);

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName("SELECT system.otel_missing")
                    .hasKind(SpanKind.CLIENT)
                    .hasStatus(StatusData.error())
                    .hasAttribute(ERROR_TYPE, InvalidQueryException.class.getName())));
  }

  @ParameterizedTest
  @MethodSource("batchScenarios")
  void batchStatement(BatchScenario scenario) {
    CqlSession session = getSession(null);
    cleanup.deferCleanup(session);

    session.execute("DROP KEYSPACE IF EXISTS batch_test");
    session.execute(
        "CREATE KEYSPACE batch_test WITH REPLICATION = {'class':'SimpleStrategy', 'replication_factor':1}");
    session.execute("CREATE TABLE batch_test.records ( id int PRIMARY KEY, num int )");
    testing().waitForTraces(3);
    testing().clearData();

    session.execute(scenario.buildBatch.apply(session));

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName(scenario.spanName)
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(
                        satisfies(NETWORK_TYPE, val -> val.isNull()),
                        equalTo(SERVER_ADDRESS, cassandraHost),
                        equalTo(SERVER_PORT, cassandraPort),
                        equalTo(NETWORK_PEER_ADDRESS, cassandraIp),
                        equalTo(NETWORK_PEER_PORT, cassandraPort),
                        equalTo(DB_SYSTEM_NAME, CASSANDRA),
                        equalTo(DB_QUERY_TEXT, scenario.queryText),
                        equalTo(DB_OPERATION_BATCH_SIZE, scenario.batchSize),
                        equalTo(DB_QUERY_SUMMARY, scenario.querySummary),
                        equalTo(DB_OPERATION_NAME, scenario.operationName),
                        equalTo(DB_COLLECTION_NAME, scenario.collectionName),
                        equalTo(CASSANDRA_CONSISTENCY_LEVEL, "LOCAL_ONE"),
                        equalTo(CASSANDRA_COORDINATOR_DC, "datacenter1"),
                        satisfies(CASSANDRA_COORDINATOR_ID, val -> val.isInstanceOf(String.class)),
                        satisfies(
                            CASSANDRA_QUERY_IDEMPOTENT, val -> val.isInstanceOf(Boolean.class)),
                        equalTo(CASSANDRA_PAGE_SIZE, 5000),
                        equalTo(CASSANDRA_SPECULATIVE_EXECUTION_COUNT, 0))));
  }

  private static Stream<Arguments> batchScenarios() {
    return Stream.of(
        argumentSet(
            "empty",
            BatchScenario.builder()
                .buildBatch(session -> BatchStatement.newInstance(DefaultBatchType.LOGGED))
                .spanName("BATCH")
                .querySummary("BATCH")
                .batchSize(0)
                .build()),
        argumentSet(
            "single",
            BatchScenario.builder()
                .buildBatch(session -> {
                  PreparedStatement insert =
                      session.prepare("INSERT INTO batch_test.records (id, num) values (?, ?)");
                  return BatchStatement.newInstance(DefaultBatchType.LOGGED, insert.bind(1, 1));
                })
                .spanName("INSERT batch_test.records")
                .queryText("INSERT INTO batch_test.records (id, num) values (?, ?)")
                .querySummary("INSERT batch_test.records")
                .operationName("INSERT")
                .collectionName("batch_test.records")
                .build()),
        argumentSet(
            "twoSameOperation",
            BatchScenario.builder()
                .buildBatch(session -> {
                  PreparedStatement insert =
                      session.prepare("INSERT INTO batch_test.records (id, num) values (?, ?)");
                  return BatchStatement.newInstance(
                      DefaultBatchType.LOGGED, insert.bind(1, 1), insert.bind(2, 2));
                })
                .spanName("BATCH INSERT batch_test.records")
                .queryText("INSERT INTO batch_test.records (id, num) values (?, ?)")
                .querySummary("BATCH INSERT batch_test.records")
                .batchSize(2)
                .operationName("BATCH INSERT")
                .collectionName("batch_test.records")
                .build()),
        argumentSet(
            "twoDifferentOperations",
            BatchScenario.builder()
                .buildBatch(session -> {
                  PreparedStatement insert =
                      session.prepare("INSERT INTO batch_test.records (id, num) values (4, ?)");
                  return BatchStatement.newInstance(
                      DefaultBatchType.LOGGED,
                      insert.bind(4),
                      SimpleStatement.newInstance(
                          "UPDATE batch_test.records SET num = 5 WHERE id = 4"));
                })
                .spanName("BATCH")
                .queryText(
                    "INSERT INTO batch_test.records (id, num) values (4, ?); UPDATE batch_test.records SET num = ? WHERE id = ?")
                .querySummary("BATCH")
                .batchSize(2)
                .operationName("BATCH")
                .collectionName("batch_test.records")
                .build()));
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("provideSyncParameters")
  void syncTest(Parameter parameter) {
    CqlSession session = getSession(parameter.keyspace);
    cleanup.deferCleanup(session);

    session.execute(parameter.queryText);

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName(parameter.spanName)
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()
                    .hasAttributesSatisfyingExactly(
                        satisfies(NETWORK_TYPE, val -> val.isNull()),
                        equalTo(SERVER_ADDRESS, cassandraHost),
                        equalTo(SERVER_PORT, cassandraPort),
                        equalTo(NETWORK_PEER_ADDRESS, cassandraIp),
                        equalTo(NETWORK_PEER_PORT, cassandraPort),
                        equalTo(DB_SYSTEM_NAME, CASSANDRA),
                        equalTo(DB_NAMESPACE, parameter.keyspace),
                        equalTo(DB_QUERY_TEXT, parameter.expectedQueryText),
                        equalTo(DB_QUERY_SUMMARY, parameter.spanName),
                        equalTo(DB_OPERATION_NAME, parameter.operation),
                        equalTo(CASSANDRA_CONSISTENCY_LEVEL, "LOCAL_ONE"),
                        equalTo(CASSANDRA_COORDINATOR_DC, "datacenter1"),
                        satisfies(CASSANDRA_COORDINATOR_ID, val -> val.isInstanceOf(String.class)),
                        satisfies(
                            CASSANDRA_QUERY_IDEMPOTENT, val -> val.isInstanceOf(Boolean.class)),
                        equalTo(CASSANDRA_PAGE_SIZE, 5000),
                        equalTo(CASSANDRA_SPECULATIVE_EXECUTION_COUNT, 0),
                        equalTo(DB_COLLECTION_NAME, parameter.table))));
  }

  @ParameterizedTest(name = "{index}: {0}")
  @MethodSource("provideAsyncParameters")
  void asyncTest(Parameter parameter) {
    CqlSession session = getSession(parameter.keyspace);
    cleanup.deferCleanup(session);

    testing()
        .runWithSpan(
            "parent",
            () ->
                session
                    .executeAsync(parameter.queryText)
                    .toCompletableFuture()
                    .whenComplete((result, throwable) -> testing().runWithSpan("child", () -> {}))
                    .join());

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
                span ->
                    span.hasName(parameter.spanName)
                        .hasKind(SpanKind.CLIENT)
                        .hasParent(trace.getSpan(0))
                        .hasAttributesSatisfyingExactly(
                            satisfies(NETWORK_TYPE, val -> val.isNull()),
                            equalTo(SERVER_ADDRESS, cassandraHost),
                            equalTo(SERVER_PORT, cassandraPort),
                            equalTo(NETWORK_PEER_ADDRESS, cassandraIp),
                            equalTo(NETWORK_PEER_PORT, cassandraPort),
                            equalTo(DB_SYSTEM_NAME, CASSANDRA),
                            equalTo(DB_NAMESPACE, parameter.keyspace),
                            equalTo(DB_QUERY_TEXT, parameter.expectedQueryText),
                            equalTo(DB_QUERY_SUMMARY, parameter.spanName),
                            equalTo(DB_OPERATION_NAME, parameter.operation),
                            equalTo(CASSANDRA_CONSISTENCY_LEVEL, "LOCAL_ONE"),
                            equalTo(CASSANDRA_COORDINATOR_DC, "datacenter1"),
                            satisfies(
                                CASSANDRA_COORDINATOR_ID, val -> val.isInstanceOf(String.class)),
                            satisfies(
                                CASSANDRA_QUERY_IDEMPOTENT, val -> val.isInstanceOf(Boolean.class)),
                            equalTo(CASSANDRA_PAGE_SIZE, 5000),
                            equalTo(CASSANDRA_SPECULATIVE_EXECUTION_COUNT, 0),
                            equalTo(DB_COLLECTION_NAME, parameter.table)),
                span ->
                    span.hasName("child").hasKind(SpanKind.INTERNAL).hasParent(trace.getSpan(0))));
  }

  private static Stream<Arguments> provideSyncParameters() {
    return Stream.of(
        Arguments.of(
            named(
                "Drop keyspace if exists",
                new Parameter(
                    null,
                    "DROP KEYSPACE IF EXISTS sync_test",
                    "DROP KEYSPACE IF EXISTS sync_test",
                    "DROP KEYSPACE",
                    "DROP",
                    null))),
        Arguments.of(
            named(
                "Create keyspace with replication",
                new Parameter(
                    null,
                    "CREATE KEYSPACE sync_test WITH REPLICATION = {'class':'SimpleStrategy', 'replication_factor':3}",
                    "CREATE KEYSPACE sync_test WITH REPLICATION = {?:?, ?:?}",
                    "CREATE KEYSPACE",
                    "CREATE",
                    null))),
        Arguments.of(
            named(
                "Create table",
                new Parameter(
                    "sync_test",
                    "CREATE TABLE sync_test.users ( id UUID PRIMARY KEY, name text )",
                    "CREATE TABLE sync_test.users ( id UUID PRIMARY KEY, name text )",
                    "CREATE TABLE sync_test.users",
                    "CREATE TABLE",
                    "sync_test.users"))),
        Arguments.of(
            named(
                "Insert data",
                new Parameter(
                    "sync_test",
                    "INSERT INTO sync_test.users (id, name) values (uuid(), 'alice')",
                    "INSERT INTO sync_test.users (id, name) values (uuid(), ?)",
                    "INSERT sync_test.users",
                    "INSERT",
                    "sync_test.users"))),
        Arguments.of(
            named(
                "Select data",
                new Parameter(
                    "sync_test",
                    "SELECT * FROM users where name = 'alice' ALLOW FILTERING",
                    "SELECT * FROM users where name = ? ALLOW FILTERING",
                    "SELECT users",
                    "SELECT",
                    "users"))));
  }

  private static Stream<Arguments> provideAsyncParameters() {
    return Stream.of(
        Arguments.of(
            named(
                "Drop keyspace if exists",
                new Parameter(
                    null,
                    "DROP KEYSPACE IF EXISTS async_test",
                    "DROP KEYSPACE IF EXISTS async_test",
                    "DROP KEYSPACE",
                    "DROP",
                    null))),
        Arguments.of(
            named(
                "Create keyspace with replication",
                new Parameter(
                    null,
                    "CREATE KEYSPACE async_test WITH REPLICATION = {'class':'SimpleStrategy', 'replication_factor':3}",
                    "CREATE KEYSPACE async_test WITH REPLICATION = {?:?, ?:?}",
                    "CREATE KEYSPACE",
                    "CREATE",
                    null))),
        Arguments.of(
            named(
                "Create table",
                new Parameter(
                    "async_test",
                    "CREATE TABLE async_test.users ( id UUID PRIMARY KEY, name text )",
                    "CREATE TABLE async_test.users ( id UUID PRIMARY KEY, name text )",
                    "CREATE TABLE async_test.users",
                    "CREATE TABLE",
                    "async_test.users"))),
        Arguments.of(
            named(
                "Insert data",
                new Parameter(
                    "async_test",
                    "INSERT INTO async_test.users (id, name) values (uuid(), 'alice')",
                    "INSERT INTO async_test.users (id, name) values (uuid(), ?)",
                    "INSERT async_test.users",
                    "INSERT",
                    "async_test.users"))),
        Arguments.of(
            named(
                "Select data",
                new Parameter(
                    "async_test",
                    "SELECT * FROM users where name = 'alice' ALLOW FILTERING",
                    "SELECT * FROM users where name = ? ALLOW FILTERING",
                    "SELECT users",
                    "SELECT",
                    "users"))));
  }

  protected static class Parameter {
    @Nullable public final String keyspace;
    public final String queryText;
    public final String expectedQueryText;
    public final String spanName;
    public final String operation;
    @Nullable public final String table;

    public Parameter(
        @Nullable String keyspace,
        String queryText,
        String expectedQueryText,
        String spanName,
        String operation,
        @Nullable String table) {
      this.keyspace = keyspace;
      this.queryText = queryText;
      this.expectedQueryText = expectedQueryText;
      this.spanName = spanName;
      this.operation = operation;
      this.table = table;
    }
  }

  protected CqlSession getSession(@Nullable String keyspace) {
    DriverConfigLoader configLoader =
        DefaultDriverConfigLoader.builder()
            .withDuration(DefaultDriverOption.REQUEST_TIMEOUT, Duration.ofSeconds(0))
            .withDuration(DefaultDriverOption.CONNECTION_INIT_QUERY_TIMEOUT, Duration.ofSeconds(10))
            .build();
    return wrap(
        addContactPoint(CqlSession.builder())
            .withConfigLoader(configLoader)
            .withLocalDatacenter("datacenter1")
            .withKeyspace(keyspace)
            .build(),
        singletonList(new InetSocketAddress(cassandraHost, cassandraPort)));
  }

  protected CqlSessionBuilder addContactPoint(CqlSessionBuilder sessionBuilder) {
    sessionBuilder.addContactPoint(new InetSocketAddress(cassandra.getHost(), cassandraPort));
    return sessionBuilder;
  }

  private CqlSession getSessionWithConfiguredContactPoints(List<InetSocketAddress> contactPoints) {
    DriverConfigLoader configLoader =
        DefaultDriverConfigLoader.builder()
            .withDuration(DefaultDriverOption.REQUEST_TIMEOUT, Duration.ofSeconds(0))
            .withDuration(DefaultDriverOption.CONNECTION_INIT_QUERY_TIMEOUT, Duration.ofSeconds(10))
            .withStringList(
                DefaultDriverOption.CONTACT_POINTS,
                contactPoints.stream()
                    .map(address -> address.getHostString() + ":" + address.getPort())
                    .collect(toList()))
            .build();
    return wrap(
        CqlSession.builder()
            .withConfigLoader(configLoader)
            .withLocalDatacenter("datacenter1")
            .build(),
        contactPoints);
  }

  private static class BatchScenario {
    final Function<CqlSession, BatchStatement> buildBatch;
    final String spanName;
    final String queryText;
    final String querySummary;
    final Long batchSize;
    final String operationName;
    final String collectionName;

    BatchScenario(Builder builder) {
      this.buildBatch = builder.buildBatch;
      this.spanName = builder.spanName;
      this.queryText = builder.queryText;
      this.querySummary = builder.querySummary;
      this.batchSize = builder.batchSize;
      this.operationName = builder.operationName;
      this.collectionName = builder.collectionName;
    }

    static Builder builder() {
      return new Builder();
    }

    static class Builder {
      private Function<CqlSession, BatchStatement> buildBatch;
      private String spanName;
      private String queryText;
      private String querySummary;
      private Long batchSize;
      private String operationName;
      private String collectionName;

      Builder buildBatch(Function<CqlSession, BatchStatement> buildBatch) {
        this.buildBatch = buildBatch;
        return this;
      }

      Builder spanName(String spanName) {
        this.spanName = spanName;
        return this;
      }

      Builder queryText(String queryText) {
        this.queryText = queryText;
        return this;
      }

      Builder querySummary(String querySummary) {
        this.querySummary = querySummary;
        return this;
      }

      Builder batchSize(long batchSize) {
        this.batchSize = batchSize;
        return this;
      }

      Builder operationName(String operationName) {
        this.operationName = operationName;
        return this;
      }

      Builder collectionName(String collectionName) {
        this.collectionName = collectionName;
        return this;
      }

      BatchScenario build() {
        return new BatchScenario(this);
      }
    }
  }
}
