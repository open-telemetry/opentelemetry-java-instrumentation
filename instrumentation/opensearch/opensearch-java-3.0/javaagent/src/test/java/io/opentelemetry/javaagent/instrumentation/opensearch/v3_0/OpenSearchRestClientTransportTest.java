/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.opensearch.v3_0;

import static io.opentelemetry.instrumentation.testing.util.TestServerServiceMapping.expectedMappedServiceName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.DbAttributes.DB_OPERATION_NAME;
import static io.opentelemetry.semconv.DbAttributes.DB_SYSTEM_NAME;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues.OPENSEARCH;
import static io.opentelemetry.semconv.incubating.ServerIncubatingAttributes.SERVER_SERVICE_NAME;
import static java.util.Arrays.asList;
import static java.util.Collections.emptyMap;
import static java.util.stream.Collectors.joining;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.util.stream.Stream;
import javax.net.ssl.SSLContext;
import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.auth.UsernamePasswordCredentials;
import org.apache.hc.client5.http.impl.auth.BasicCredentialsProvider;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManager;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.client5.http.ssl.NoopHostnameVerifier;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.nio.ssl.TlsStrategy;
import org.apache.hc.core5.ssl.SSLContexts;
import org.apache.hc.core5.ssl.TrustStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.opensearch.client.Node;
import org.opensearch.client.RestClient;
import org.opensearch.client.json.jackson.JacksonJsonpMapper;
import org.opensearch.client.opensearch.OpenSearchAsyncClient;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch.cluster.HealthResponse;
import org.opensearch.client.opensearch.core.BulkRequest;
import org.opensearch.client.opensearch.core.BulkResponse;
import org.opensearch.client.opensearch.core.bulk.BulkResponseItem;
import org.opensearch.client.transport.OpenSearchTransport;
import org.opensearch.client.transport.rest_client.RestClientTransport;

// RestClientTransport is deprecated but still correct for OpenSearch Java 3.0.
@SuppressWarnings("deprecation")
class OpenSearchRestClientTransportTest extends AbstractOpenSearchTest {

  @RegisterExtension
  static final AgentInstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes("io.opentelemetry.apache-httpclient-5.0")
          .build();

  @Override
  protected InstrumentationExtension getTesting() {
    return testing;
  }

  @Override
  protected OpenSearchClient buildOpenSearchClient() throws Exception {
    return new OpenSearchClient(buildTransport(configuredHost()));
  }

  @Override
  protected OpenSearchAsyncClient buildOpenSearchAsyncClient() throws Exception {
    return new OpenSearchAsyncClient(buildTransport(configuredHost()));
  }

  @ParameterizedTest
  @CsvSource({"false, false", "false, true", "true, false", "true, true"})
  void bulkItemFailures(boolean async, boolean failItem) throws Exception {
    String index = "bulk-" + async + "-" + failItem;
    BulkRequest request =
        BulkRequest.of(bulk ->
            bulk.index(index)
                .operations(op -> op.create(create -> create.id("1").document(emptyMap())))
                .operations(op ->
                    op.create(create -> create.id(failItem ? "1" : "2").document(emptyMap()))));

    BulkResponse response =
        async ? openSearchAsyncClient.bulk(request).get() : openSearchClient.bulk(request);

    assertThat(response.errors()).isEqualTo(failItem);
    assertThat(response.items())
        .extracting(BulkResponseItem::status)
        .containsExactly(201, failItem ? 409 : 201);

    String errorType = failItem ? "409" : null;
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasKind(SpanKind.CLIENT)
                    .hasStatus(failItem ? StatusData.error() : StatusData.unset())
                    .hasAttributesSatisfyingExactly(
                        equalTo(DB_SYSTEM_NAME, OPENSEARCH),
                        equalTo(DB_OPERATION_NAME, "POST"),
                        equalTo(SERVER_ADDRESS, httpHost.getHost()),
                        equalTo(SERVER_PORT, httpHost.getPort()),
                        equalTo(ERROR_TYPE, errorType)),
            span ->
                span.hasName("POST")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatus(StatusData.unset())
                    .hasAttributesSatisfyingExactly(
                        equalTo(NETWORK_PROTOCOL_VERSION, "1.1"),
                        equalTo(SERVER_ADDRESS, httpHost.getHost()),
                        equalTo(SERVER_PORT, httpHost.getPort()),
                        equalTo(HTTP_REQUEST_METHOD, "POST"),
                        equalTo(URL_FULL, httpHost + "/" + index + "/_bulk"),
                        equalTo(HTTP_RESPONSE_STATUS_CODE, 200),
                        equalTo(SERVER_SERVICE_NAME, expectedMappedServiceName()),
                        equalTo(ERROR_TYPE, null))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.opensearch-java-3.0",
        metric ->
            metric
                .hasName("db.client.operation.duration")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasAttributes(
                            Attributes.builder()
                                .put(DB_SYSTEM_NAME, OPENSEARCH)
                                .put(DB_OPERATION_NAME, "POST")
                                .put(SERVER_ADDRESS, httpHost.getHost())
                                .put(SERVER_PORT, httpHost.getPort())
                                .put(ERROR_TYPE, errorType)
                                .build())));
  }

  @Test
  void configuredNodeListIsSorted() throws Exception {
    OpenSearchTransport transport = buildTransport(hostThatIsDown(), configuredHost());
    cleanup.deferCleanup(transport);
    OpenSearchClient nodeListClient = new OpenSearchClient(transport);

    HealthResponse healthResponse = nodeListClient.cluster().health();
    assertThat(healthResponse).isNotNull();

    assertNodeListTarget(
        Stream.of(httpHost.getHost() + ":" + httpHost.getPort(), httpHost.getHost() + ":61")
            .sorted()
            .collect(joining(",")));
  }

  @Test
  void targetDoesNotFollowNodeChangesBeforeTransportConstruction() throws Exception {
    RestClient restClient = buildRestClient(configuredHost());
    restClient.setNodes(asList(new Node(configuredHost()), new Node(hostThatIsDown())));
    OpenSearchTransport transport = new RestClientTransport(restClient, new JacksonJsonpMapper());
    cleanup.deferCleanup(transport);
    OpenSearchClient client = new OpenSearchClient(transport);

    HealthResponse healthResponse = client.cluster().health();
    assertThat(healthResponse).isNotNull();
    getTesting()
        .waitAndAssertTraces(trace ->
            assertThat(trace.getSpan(0))
                .hasAttributesSatisfyingExactly(
                    equalTo(DB_SYSTEM_NAME, OPENSEARCH),
                    equalTo(DB_OPERATION_NAME, "GET"),
                    equalTo(SERVER_ADDRESS, httpHost.getHost()),
                    equalTo(SERVER_PORT, Long.valueOf(httpHost.getPort()))));
  }

  private HttpHost configuredHost() {
    return new HttpHost("https", httpHost.getHost(), httpHost.getPort());
  }

  private HttpHost hostThatIsDown() {
    // nothing listens on this port, so the request is served by the running server after a retry
    return new HttpHost("https", httpHost.getHost(), 61);
  }

  private OpenSearchTransport buildTransport(HttpHost... hosts) throws Exception {
    return new RestClientTransport(buildRestClient(hosts), new JacksonJsonpMapper());
  }

  private RestClient buildRestClient(HttpHost... hosts) throws Exception {
    TrustStrategy acceptingTrustStrategy = (certificate, authType) -> true;
    SSLContext sslContext =
        SSLContexts.custom().loadTrustMaterial(null, acceptingTrustStrategy).build();
    TlsStrategy tlsStrategy =
        ClientTlsStrategyBuilder.create()
            .setHostnameVerifier(NoopHostnameVerifier.INSTANCE)
            .setSslContext(sslContext)
            .build();
    PoolingAsyncClientConnectionManager connectionManager =
        PoolingAsyncClientConnectionManagerBuilder.create().setTlsStrategy(tlsStrategy).build();

    BasicCredentialsProvider credentialsProvider = new BasicCredentialsProvider();
    credentialsProvider.setCredentials(
        new AuthScope(null, -1),
        new UsernamePasswordCredentials(
            opensearch.getUsername(), opensearch.getPassword().toCharArray()));

    return RestClient.builder(hosts)
        .setHttpClientConfigCallback(httpClientBuilder ->
            httpClientBuilder
                .setConnectionManager(connectionManager)
                .setDefaultCredentialsProvider(credentialsProvider))
        .build();
  }
}
