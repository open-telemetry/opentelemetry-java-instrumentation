/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.clickhouse.clientv1.v0_5;

import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.clickhouse.client.ClickHouseClient;
import com.clickhouse.client.ClickHouseNode;
import com.clickhouse.client.ClickHouseNodes;
import com.clickhouse.client.ClickHouseRequest;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import java.util.Collection;
import java.util.Collections;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClickHouseClientV1SingletonsTest {

  private final ClickHouseClient client = ClickHouseClient.builder().build();

  @AfterEach
  void tearDown() {
    client.close();
  }

  @Test
  void testConfiguredNodesPreserveOrderAndRenderPortsAndIpv6() {
    ClickHouseNode first =
        ClickHouseNode.builder(ClickHouseNode.of("http://first.example"))
            .host("2001:db8::1")
            .port(9123)
            .build();
    ClickHouseNode second = ClickHouseNode.of("http://second.example");
    ClickHouseNode third =
        ClickHouseNode.builder(ClickHouseNode.of("http://third.example")).port(8124).build();

    ServerTarget serverTarget =
        ClickHouseClientV1Singletons.serverTarget(
            requestWithNodes(Collections.unmodifiableList(asList(first, second, third))));

    assertThat(serverTarget).isNotNull();
    assertThat(serverTarget.getAddress())
        .isEqualTo("[2001:db8::1]:9123,second.example:8123,third.example:8124");
    assertThat(serverTarget.getPort()).isNull();
  }

  @Test
  void testConfiguredBracketedIpv6() {
    ServerTarget serverTarget =
        ClickHouseClientV1Singletons.serverTarget(
            requestWithNodes(singletonList(ClickHouseNode.of("http://[2001:db8::1]:8123"))));

    assertThat(serverTarget).isNotNull();
    assertThat(serverTarget.getAddress()).isEqualTo("2001:db8::1");
    assertThat(serverTarget.getPort()).isNull();
  }

  @Test
  void testConfiguredSingleEndpointOmitsDefaultPortAndReportsNonDefaultPortSeparately() {
    ServerTarget serverTarget =
        ClickHouseClientV1Singletons.serverTarget(
            requestWithNodes(singletonList(ClickHouseNode.of("http://default.example"))));

    assertThat(serverTarget).isNotNull();
    assertThat(serverTarget.getAddress()).isEqualTo("default.example");
    assertThat(serverTarget.getPort()).isNull();

    serverTarget =
        ClickHouseClientV1Singletons.serverTarget(
            requestWithNodes(singletonList(ClickHouseNode.of("http://single.example:9123"))));

    assertThat(serverTarget).isNotNull();
    assertThat(serverTarget.getAddress()).isEqualTo("single.example");
    assertThat(serverTarget.getPort()).isEqualTo(9123);
  }

  @Test
  void testConfiguredNodeTrimsSurroundingWhitespace() {
    ClickHouseNode node =
        ClickHouseNode.builder(ClickHouseNode.of("http://safe.example"))
            .host(" unsafe.example ")
            .build();

    ServerTarget serverTarget =
        ClickHouseClientV1Singletons.serverTarget(requestWithNodes(singletonList(node)));

    assertThat(serverTarget).isNotNull();
    assertThat(serverTarget.getAddress()).isEqualTo("unsafe.example");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "user:password@unsafe.example",
        "user@unsafe.example",
        "host.example%3fpassword%3dsecret",
        "first.example,second.example",
        "host=bad"
      })
  void testConfiguredNodesRejectUnsafeOrMalformedHosts(String host) {
    ClickHouseNode unsafe =
        ClickHouseNode.builder(ClickHouseNode.of("http://safe.example")).host(host).build();

    assertThat(ClickHouseClientV1Singletons.serverTarget(requestWithNodes(singletonList(unsafe))))
        .isNull();
  }

  @Test
  void testConfiguredNodesRejectIpv6EncodedZoneDelimiter() {
    ClickHouseNode unsafe =
        ClickHouseNode.builder(ClickHouseNode.of("http://safe.example"))
            .host("fe80::1%3Apassword")
            .build();

    assertThat(ClickHouseClientV1Singletons.serverTarget(requestWithNodes(singletonList(unsafe))))
        .isNull();
  }

  @Test
  void testCopiedSealedRequestRetainsConfiguredTarget() {
    ClickHouseNode first = ClickHouseNode.of("http://first.example:9123");
    ClickHouseNode second = ClickHouseNode.of("http://second.example:9124");
    ClickHouseNodes nodes = ClickHouseNodes.of("http://first.example:9123,second.example:9124");
    ClickHouseClientV1Singletons.captureConfiguredNodes(nodes, asList(first, second));
    ClickHouseRequest<?> request = client.read(nodes).query("select 1");
    ClickHouseRequest<?> sealed = request.seal();
    ClickHouseClientV1Singletons.copyServerTarget(request, sealed);
    ClickHouseRequest<?> copied = sealed.copy();
    ClickHouseClientV1Singletons.copyServerTarget(sealed, copied);

    ServerTarget serverTarget = ClickHouseClientV1Singletons.serverTarget(copied);

    assertThat(serverTarget).isNotNull();
    assertThat(serverTarget.getAddress()).isEqualTo("first.example:9123,second.example:9124");
    assertThat(serverTarget.getPort()).isNull();
  }

  private ClickHouseRequest<?> requestWithNodes(Collection<ClickHouseNode> configuredNodes) {
    ClickHouseNodes nodes = mock(ClickHouseNodes.class);
    ClickHouseClientV1Singletons.captureConfiguredNodes(nodes, configuredNodes);
    return client.read(nodes);
  }
}
