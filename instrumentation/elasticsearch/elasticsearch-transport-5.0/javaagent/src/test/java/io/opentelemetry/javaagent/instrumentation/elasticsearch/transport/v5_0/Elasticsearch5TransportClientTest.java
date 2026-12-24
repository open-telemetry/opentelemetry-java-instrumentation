/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.elasticsearch.transport.v5_0;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_ADDRESS;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PEER_PORT;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.ELASTICSEARCH;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.elasticsearch.cluster.ClusterName.CLUSTER_NAME_SETTING;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.javaagent.instrumentation.elasticsearch.transport.common.v5_0.AbstractElasticsearchTransportClientTest;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.File;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.elasticsearch.action.bulk.BulkItemResponse;
import org.elasticsearch.action.bulk.BulkResponse;
import org.elasticsearch.client.Client;
import org.elasticsearch.client.FilterClient;
import org.elasticsearch.client.transport.TransportClient;
import org.elasticsearch.common.settings.Settings;
import org.elasticsearch.common.transport.InetSocketTransportAddress;
import org.elasticsearch.common.transport.TransportAddress;
import org.elasticsearch.env.Environment;
import org.elasticsearch.node.Node;
import org.elasticsearch.node.internal.InternalSettingsPreparer;
import org.elasticsearch.rest.RestStatus;
import org.elasticsearch.transport.Netty3Plugin;
import org.elasticsearch.transport.TransportService;
import org.elasticsearch.transport.client.PreBuiltTransportClient;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class Elasticsearch5TransportClientTest extends AbstractElasticsearchTransportClientTest {
  private static final Logger logger =
      LoggerFactory.getLogger(Elasticsearch5TransportClientTest.class);

  private static final String CLUSTER_NAME = UUID.randomUUID().toString();
  private static final String DOWN_HOST = "es.example.com";
  private static Node testNode;
  private static TransportAddress tcpPublishAddress;
  private static TransportAddress addressThatIsDown;
  private static TransportClient client;

  @BeforeAll
  static void setUp(@TempDir File esWorkingDir) throws UnknownHostException {
    logger.info("ES work dir: {}", esWorkingDir);

    Settings settings =
        Settings.builder()
            .put("path.home", esWorkingDir.getPath())
            .put("transport.type", "netty3")
            .put("http.type", "netty3")
            .put("transport.tcp.port", "0")
            .put(CLUSTER_NAME_SETTING.getKey(), CLUSTER_NAME)
            .build();
    testNode =
        new Node(
            new Environment(InternalSettingsPreparer.prepareSettings(settings)),
            singletonList(Netty3Plugin.class)) {};
    cleanup.deferAfterAll(testNode);
    startNode(testNode);

    tcpPublishAddress =
        testNode.injector().getInstance(TransportService.class).boundAddress().publishAddress();
    // a configured endpoint that names a host nothing listens on, reachable only through the
    // loopback bytes it carries
    addressThatIsDown =
        new InetSocketTransportAddress(
            InetAddress.getByAddress(DOWN_HOST, InetAddress.getLoopbackAddress().getAddress()),
            tcpPublishAddress.getPort() + 1);

    client =
        new PreBuiltTransportClient(
            Settings.builder()
                // Since we use listeners to close spans this should make our span closing
                // deterministic which is good for tests
                .put("thread_pool.listener.size", 1)
                .put(CLUSTER_NAME_SETTING.getKey(), CLUSTER_NAME)
                .build());
    cleanup.deferAfterAll(client);
    client.addTransportAddress(tcpPublishAddress);
    testing.runWithSpan(
        "setup",
        () ->
            // this may potentially create multiple requests and therefore multiple spans, so we
            // wrap this call
            // into a top level trace to get exactly one trace in the result.
            client
                .admin()
                .cluster()
                .prepareHealth()
                .setWaitForYellowStatus()
                .execute()
                .actionGet(TIMEOUT));
    testing.waitForTraces(1);
  }

  @Override
  protected TransportClient client() {
    return client;
  }

  @Override
  protected String getAddress() {
    return tcpPublishAddress.getAddress();
  }

  @Override
  protected int getPort() {
    return tcpPublishAddress.getPort();
  }

  @Override
  protected boolean hasWriteVersion() {
    return false;
  }

  @SuppressWarnings("deprecation") // using deprecated semconv
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void bulkItemFailures(boolean failItem) {
    String index = "bulk-" + failItem;
    String type = "test-type";
    assertThat(
            client
                .admin()
                .indices()
                .prepareCreate(index)
                .addMapping(type, emptyMap())
                .get()
                .isAcknowledged())
        .isTrue();
    cleanup.deferCleanup(() -> client.admin().indices().prepareDelete(index).get());
    testing.waitForTraces(1);
    testing.clearData();

    BulkResponse response =
        client
            .prepareBulk()
            .add(client.prepareIndex(index, type, "1").setSource(emptyMap()).setCreate(true))
            .add(
                client
                    .prepareIndex(index, type, failItem ? "1" : "2")
                    .setSource(emptyMap())
                    .setCreate(true))
            .get();

    assertThat(response.hasFailures()).isEqualTo(failItem);
    assertThat(response.getItems())
        .extracting(BulkItemResponse::status)
        .containsExactly(RestStatus.CREATED, failItem ? RestStatus.CONFLICT : RestStatus.CREATED);

    String operation = "indices:data/write/bulk";
    String errorType = failItem ? "409" : null;
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasKind(SpanKind.CLIENT)
                .hasStatus(failItem ? StatusData.error() : StatusData.unset())
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, ELASTICSEARCH),
                    equalTo(DB_OPERATION_NAME, operation),
                    equalTo(DB_RESPONSE_STATUS_CODE, null),
                    equalTo(ERROR_TYPE, errorType),
                    equalTo(SERVER_ADDRESS, getAddress()),
                    equalTo(SERVER_PORT, getPort() == 9300 ? null : (long) getPort()),
                    equalTo(NETWORK_PEER_ADDRESS, getAddress()),
                    equalTo(NETWORK_PEER_PORT, getPort()),
                    equalTo(stringKey("elasticsearch.action"), experimental("BulkAction")),
                    equalTo(stringKey("elasticsearch.request"), experimental("BulkRequest")))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.elasticsearch-transport-5.0",
        metric ->
            metric
                .hasName("db.client.operation.duration")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasAttributes(
                            Attributes.builder()
                                .put(DB_SYSTEM_NAME, ELASTICSEARCH)
                                .put(DB_OPERATION_NAME, operation)
                                .put(SERVER_ADDRESS, getAddress())
                                .put(SERVER_PORT, getPort() == 9300 ? null : (long) getPort())
                                .put(NETWORK_PEER_ADDRESS, getAddress())
                                .put(NETWORK_PEER_PORT, getPort())
                                .put(ERROR_TYPE, errorType)
                                .build())));
  }

  @Test
  void configuredAddressChangesBeforeFirstRequestAreSnapshotted() {
    TransportClient addressListClient = newClient();
    testing.runWithSpan(
        "setup",
        () -> {
          addressListClient.addTransportAddress(tcpPublishAddress);
          // nothing listens on this address; the configured target names it all the same
          addressListClient.addTransportAddress(addressThatIsDown);
          // adding an address makes the client reach out to it, which reports telemetry of its own
          clusterHealth(addressListClient);
        });
    testing.waitForTraces(1);
    testing.clearData();

    clusterHealth(addressListClient);

    assertConfiguredTarget(configuredAddressListWithMixedPorts(), null);
  }

  @Test
  void concurrentAddressChangesPublishFinalSnapshot() {
    TransportClient addressListClient = connectedClient();
    ExecutorService executor = Executors.newFixedThreadPool(2);
    cleanup.deferCleanup(executor::shutdownNow);
    CompletableFuture<Void> start = new CompletableFuture<>();
    CompletableFuture<Void> add =
        start.thenRunAsync(
            () -> addressListClient.addTransportAddress(addressThatIsDown), executor);
    CompletableFuture<Void> remove =
        start.thenRunAsync(
            () -> addressListClient.removeTransportAddress(addressThatIsDown), executor);

    testing.runWithSpan(
        "setup",
        () -> {
          start.complete(null);
          assertThat(add).succeedsWithin(Duration.ofSeconds(10));
          assertThat(remove).succeedsWithin(Duration.ofSeconds(10));
        });
    testing.waitForTraces(1);
    testing.clearData();

    boolean hasDownAddress = addressListClient.transportAddresses().contains(addressThatIsDown);
    clusterHealth(addressListClient);
    assertConfiguredTarget(hasDownAddress ? configuredAddressListWithMixedPorts() : null, null);
  }

  @Test
  void threeArgumentFilterClientTracksExplicitAddressChanges() {
    TransportClient singleAddressClient = newClient();
    Client filteredClient = new TestFilterClient(singleAddressClient);
    testing.runWithSpan(
        "setup",
        () -> {
          singleAddressClient.addTransportAddress(tcpPublishAddress);
          clusterHealth(filteredClient);
        });
    testing.waitForTraces(1);
    testing.clearData();

    clusterHealth(filteredClient);
    assertConfiguredTarget(null, null);
    testing.clearData();

    testing.runWithSpan("setup", () -> singleAddressClient.addTransportAddress(addressThatIsDown));
    testing.waitForTraces(1);
    testing.clearData();

    clusterHealth(filteredClient);
    assertConfiguredTarget(configuredAddressListWithMixedPorts(), null);
    testing.clearData();

    testing.runWithSpan(
        "setup", () -> singleAddressClient.removeTransportAddress(addressThatIsDown));
    testing.waitForTraces(1);
    testing.clearData();

    clusterHealth(filteredClient);
    assertConfiguredTarget(null, null);
  }

  private static void clusterHealth(Client client) {
    client.admin().cluster().prepareHealth().execute().actionGet(TIMEOUT);
  }

  private void assertConfiguredTarget(String addressList, Long sharedPort) {
    String serverAddress = addressList == null ? getAddress() : addressList;
    Long serverPort;
    if (addressList == null) {
      serverPort = getPort() == 9300 ? null : Long.valueOf(getPort());
    } else {
      serverPort = sharedPort;
    }
    String stableSpanName =
        "cluster:monitor/health " + serverAddress + (serverPort == null ? "" : ":" + serverPort);
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(stableSpanName)
                .hasKind(SpanKind.CLIENT)
                .hasAttributesSatisfyingExactly(
                    clusterHealthAttributes(serverAddress, serverPort))));
  }

  private String configuredAddressListWithMixedPorts() {
    return getAddress() + ":" + getPort() + "," + DOWN_HOST + ":" + addressThatIsDown.getPort();
  }

  private static TransportClient connectedClient() {
    TransportClient connectedClient = newClient();
    testing.runWithSpan(
        "setup",
        () -> {
          connectedClient.addTransportAddress(tcpPublishAddress);
          clusterHealth(connectedClient);
        });
    testing.waitForTraces(1);
    testing.clearData();
    return connectedClient;
  }

  private static TransportClient newClient() {
    TransportClient newClient =
        new PreBuiltTransportClient(
            Settings.builder()
                .put("thread_pool.listener.size", 1)
                // keep the background node sampler from reporting telemetry of its own
                .put("client.transport.nodes_sampler_interval", "5m")
                .put(CLUSTER_NAME_SETTING.getKey(), CLUSTER_NAME)
                .build());
    cleanup.deferCleanup(newClient);
    return newClient;
  }

  private static class TestFilterClient extends FilterClient {

    TestFilterClient(TransportClient delegate) {
      super(Settings.EMPTY, delegate.threadPool(), delegate);
    }
  }
}
