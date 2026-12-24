/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.clickhouse.clientv2.v0_8;

import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.clickhouse.client.api.Client;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.javaagent.instrumentation.clickhouse.client.common.v0_5.ClickHouseDbRequest;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClickHouseClientV2SingletonsTest {

  @Test
  void testCapturedPeerFollowsEachContactedEndpoint() {
    ClickHouseDbRequest request = ClickHouseDbRequest.create(null, null, "default", "select 1");
    assertCapturedPeer(request, null, null);

    ClickHouseClientV2Singletons.capturePeer(request, new TestEndpoint("first.example", 9123));
    assertCapturedPeer(request, "first.example", 9123);

    ClickHouseClientV2Singletons.capturePeer(request, new TestEndpoint("second.example", 9124));
    assertCapturedPeer(request, "second.example", 9124);
  }

  @Test
  void testPeerAccessorFailureDoesNotReplaceCapturedPeer() {
    ClickHouseDbRequest request = ClickHouseDbRequest.create(null, null, "default", "select 1");
    ClickHouseClientV2Singletons.capturePeer(request, new TestEndpoint("first.example", 9123));
    TestEndpoint endpoint = mock(TestEndpoint.class);
    when(endpoint.getHost()).thenReturn("second.example");
    when(endpoint.getPort()).thenThrow(new IllegalStateException("port accessor failed"));

    ClickHouseClientV2Singletons.capturePeer(request, endpoint);

    assertCapturedPeer(request, "first.example", 9123);
  }

  @Test
  void testConfiguredEndpointsSortNaturallyAndOmitDefaultPorts() {
    assertServerTarget(
        new HashSet<>(asList("https://z.example:8443", "http://a.example:8123")),
        "a.example,z.example",
        null);
    assertServerTarget(new HashSet<>(asList("http://single.example:9123")), "single.example", 9123);
  }

  @Test
  void testConfiguredEndpointsInlineNonDefaultPortsAndIpv6() {
    assertServerTarget(
        new HashSet<>(asList("http://z.example:9123", "https://[2001:db8::1]:9443")),
        "[2001:db8::1]:9443,z.example:9123",
        null);
  }

  @Test
  void testConfiguredEndpointsExtractPortFromLegacyUnbracketedIpv6() {
    assertServerTarget(new HashSet<>(asList("http://2001:db8::1:9123")), "2001:db8::1", 9123);
  }

  @Test
  void testInitialPeerUsesEffectivePort() {
    assertCurrentPeer(new HashSet<>(asList("http://single.example")), "single.example", 8123);
  }

  @Test
  void testInitialPeerWithoutKnownPortIsOmitted() {
    assertCurrentPeer(new HashSet<>(asList("custom://single.example")), null, null);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://user:password@host.example:8123",
        "http://host.example:not-a-port",
        "http://[example.com]:8123",
        "http://[fe80::1%3Apassword]:8123",
        "http://host.example%3fpassword%3dsecret:8123",
        "http://first.example,second.example:8123",
        " http://host.example:8123",
        "://host.example:8123",
        "1http://host.example:8123",
        "ht^tp://host.example:8123",
        "http://",
        "http:///"
      })
  void testConfiguredEndpointsRejectUnsafeOrMalformedValues(String endpoint) {
    assertServerTarget(new HashSet<>(asList(endpoint)), null, null);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "fe80::1%3Apassword",
        "fe80::1%40password",
        "fe80::1%2Fpassword",
        "fe80::1%3Fpassword",
        "fe80::1%23password",
        "fe80::1%5Cpassword",
        "fe80::1%25password",
        "fe80::1%3Dpassword"
      })
  void testConfiguredEndpointsRejectIpv6EncodedZoneDelimiters(String host) {
    assertServerTarget(new HashSet<>(asList("http://[" + host + "]:8123")), null, null);
  }

  @Test
  void testUnsafePeerEndpointIsOmitted() {
    assertCurrentPeer(new HashSet<>(asList("http://host.example%3fsecret:8123")), null, null);
  }

  private static void assertServerTarget(Set<String> endpoints, String address, Integer port) {
    ServerTarget serverTarget = ClickHouseClientV2Singletons.parseConfiguredServerTarget(endpoints);
    if (address == null) {
      assertThat(serverTarget).isNull();
      return;
    }

    assertThat(serverTarget).isNotNull();
    assertThat(serverTarget.getAddress()).isEqualTo(address);
    assertThat(serverTarget.getPort()).isEqualTo(port);
  }

  private static void assertCurrentPeer(Set<String> endpoints, String address, Integer port) {
    Client client = mock(Client.class);
    when(client.getEndpoints()).thenReturn(endpoints);
    ServerTarget peer = ClickHouseClientV2Singletons.currentServerInfo(client).getPeer();
    if (address == null) {
      assertThat(peer).isNull();
      return;
    }

    assertThat(peer).isNotNull();
    assertThat(peer.getAddress()).isEqualTo(address);
    assertThat(peer.getPort()).isEqualTo(port);
  }

  private static void assertCapturedPeer(
      ClickHouseDbRequest request, String address, Integer port) {
    assertThat(request.getPeerAddress()).isEqualTo(address);
    assertThat(request.getPeerPort()).isEqualTo(port);
  }

  /**
   * Stands in for the node or endpoint object that the ClickHouse client hands to its HTTP helper
   * for a single attempt. The instrumentation reads the host and the port off it reflectively,
   * because the library names that object differently across the supported versions.
   */
  public static class TestEndpoint {
    private final String host;
    private final int port;

    TestEndpoint(String host, int port) {
      this.host = host;
      this.port = port;
    }

    public String getHost() {
      return host;
    }

    public int getPort() {
      return port;
    }
  }
}
