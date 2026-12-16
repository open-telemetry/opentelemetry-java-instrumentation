/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spymemcached.v2_12;

import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.semconv.network.ServerAttributesExtractor;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import net.spy.memcached.MemcachedConnection;
import net.spy.memcached.MemcachedNode;
import net.spy.memcached.ops.OperationErrorType;
import net.spy.memcached.ops.OperationException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

class SpymemcachedAttributesGetterTest {

  private final SpymemcachedAttributesGetter getter = new SpymemcachedAttributesGetter();

  @Test
  void usesOperationCategoryWithoutProtocolStatus() {
    assertThat(
            getter.getErrorType(
                null, null, new OperationException(OperationErrorType.SERVER, "details")))
        .isEqualTo("SERVER");
  }

  @Test
  void usesExceptionFallbackWithoutSpecificCategory() {
    assertThat(getter.getErrorType(null, null, new OperationException()))
        .isEqualTo(OperationException.class.getName());
    assertThat(getter.getErrorType(null, null, new OperationException(null, "details")))
        .isEqualTo(OperationException.class.getName());
  }

  @Test
  void singleDefaultPortIsOmitted() {
    SpymemcachedRequest request = request(singletonList(node("one.example", 11211)));
    request.setHandlingNode(memcachedNode("selected.example", 11212));

    assertThat(getter.getServerAddress(request)).isEqualTo("one.example");
    assertThat(getter.getServerPort(request)).isEqualTo(null);
  }

  @Test
  void customPortsStayInlineInMultiEndpointTelemetry() {
    SpymemcachedRequest request =
        request(asList(node("one.example", 11212), node("two.example", 11212)));
    request.setHandlingNode(memcachedNode("two.example", 11212));

    assertThat(getter.getServerAddress(request)).isEqualTo("one.example:11212,two.example:11212");
    assertThat(getter.getServerPort(request)).isEqualTo(null);
  }

  @Test
  void mixedPortsStayInlineInTelemetry() {
    SpymemcachedRequest request =
        request(asList(node("one.example", 11211), node("two.example", 11212)));
    request.setHandlingNode(memcachedNode("selected.example", 11213));

    assertThat(getter.getServerAddress(request)).isEqualTo("one.example:11211,two.example:11212");
    assertThat(getter.getServerPort(request)).isEqualTo(null);
  }

  @Test
  void clientWithoutAConfiguredTargetDoesNotUseHandlingNodeAsServer() {
    SpymemcachedRequest request =
        SpymemcachedRequest.create(mock(MemcachedConnection.class), "asyncGet");
    request.setHandlingNode(memcachedNode("one.example", 11211));

    assertThat(getter.getServerAddress(request)).isEqualTo(null);
    assertThat(getter.getServerPort(request)).isEqualTo(null);
  }

  @Test
  void selectedNodeIsNotUsedAsAnUnconfiguredServer() {
    MemcachedConnection connection = mock(MemcachedConnection.class);
    SpymemcachedRequest request = SpymemcachedRequest.create(connection, "asyncGet");
    request.setHandlingNode(memcachedNode("selected.example", 11212));
    AttributesBuilder attributes = Attributes.builder();

    extractServerAttributes(attributes, request);

    Attributes result = attributes.build();
    assertThat(result.get(SERVER_ADDRESS)).isEqualTo(null);
    assertThat(result.get(SERVER_PORT)).isEqualTo(null);
  }

  @Test
  void selectedNodeDoesNotOverwriteConfiguredTarget() {
    MemcachedConnection connection = mock(MemcachedConnection.class);
    SpymemcachedSingletons.setServerTarget(
        connection, asList(node("one.example", 11212), node("two.example", 11212)));
    SpymemcachedRequest request = SpymemcachedRequest.create(connection, "asyncGet");
    request.setHandlingNode(memcachedNode("selected.example", 11213));
    AttributesBuilder attributes = Attributes.builder();
    attributes.put(SERVER_ADDRESS, getter.getServerAddress(request));
    Integer serverPort = getter.getServerPort(request);
    if (serverPort != null) {
      attributes.put(SERVER_PORT, serverPort);
    }

    extractServerAttributes(attributes, request);

    Attributes result = attributes.build();
    assertThat(result.get(SERVER_ADDRESS)).isEqualTo("one.example:11212,two.example:11212");
    assertThat(result.get(SERVER_PORT)).isEqualTo(null);
    assertThat(request.getServerTarget().getAddress())
        .isEqualTo("one.example:11212,two.example:11212");
  }

  @Test
  void resolvedHandlingNodeIsTheNetworkPeer() throws UnknownHostException {
    SpymemcachedRequest request = request(singletonList(node("one.example", 11211)));
    InetSocketAddress peer =
        new InetSocketAddress(InetAddress.getByAddress(new byte[] {10, 20, 30, 40}), 11211);
    request.setHandlingNode(memcachedNode(peer));

    assertThat(getter.getNetworkPeerSocketAddress(request, null)).isEqualTo(peer);
    assertThat(getter.getNetworkPeerAddress(request, null)).isEqualTo("10.20.30.40");
    assertThat(getter.getNetworkPeerPort(request, null)).isEqualTo(11211);
  }

  @Test
  void unresolvedHandlingNodeIsPreservedWithoutResolving() {
    SpymemcachedRequest request = request(singletonList(node("one.example", 11211)));
    InetSocketAddress unresolved = node("unresolved.example", 11211);
    request.setHandlingNode(memcachedNode(unresolved));

    assertThat(getter.getNetworkPeerSocketAddress(request, null)).isEqualTo(unresolved);
    assertThat(getter.getNetworkPeerAddress(request, null)).isNull();
    assertThat(getter.getNetworkPeerPort(request, null)).isEqualTo(11211);
  }

  @Test
  void unsupportedRetryHasNoNetworkAddressOrPort() throws UnknownHostException {
    SpymemcachedRequest request = request(singletonList(node("one.example", 11211)));
    InetSocketAddress peer =
        new InetSocketAddress(InetAddress.getByAddress(new byte[] {10, 20, 30, 40}), 11211);
    request.setHandlingNode(memcachedNode(peer));

    assertThat(getter.getNetworkPeerAddress(request, null)).isEqualTo("10.20.30.40");
    assertThat(getter.getNetworkPeerPort(request, null)).isEqualTo(11211);

    MemcachedNode unsupportedNode = mock(MemcachedNode.class);
    when(unsupportedNode.getSocketAddress())
        .thenReturn(
            new SocketAddress() {
              private static final long serialVersionUID = 1L;
            });
    request.setRetryHandlingNode(unsupportedNode);

    assertThat(getter.getNetworkPeerAddress(request, null)).isNull();
    assertThat(getter.getNetworkPeerPort(request, null)).isNull();
  }

  @Test
  @EnabledForJreRange(min = JRE.JAVA_16)
  void unixHandlingNodeSurvivesRetryButNotMultiNodeRouting() throws ReflectiveOperationException {
    SpymemcachedRequest request = request(singletonList(node("one.example", 11211)));
    SocketAddress peer =
        (SocketAddress)
            Class.forName("java.net.UnixDomainSocketAddress")
                .getMethod("of", String.class)
                .invoke(null, "memcached.sock");
    request.setHandlingNode(memcachedNode("one.example", 11211));
    request.setRetryHandlingNode(memcachedNode(peer));

    assertThat(getter.getNetworkPeerSocketAddress(request, null)).isSameAs(peer);

    request.setHandlingNode(memcachedNode("two.example", 11212));

    assertThat(getter.getNetworkPeerSocketAddress(request, null)).isNull();
  }

  @Test
  void addressAndPortReadsUseTheEnqueueTimeSnapshot() throws UnknownHostException {
    SpymemcachedRequest request = request(singletonList(node("one.example", 11211)));
    InetSocketAddress first =
        new InetSocketAddress(InetAddress.getByAddress(new byte[] {10, 20, 30, 40}), 11211);
    InetSocketAddress second =
        new InetSocketAddress(InetAddress.getByAddress(new byte[] {10, 20, 30, 41}), 11212);
    AtomicReference<InetSocketAddress> address = new AtomicReference<>(first);
    MemcachedNode node = mock(MemcachedNode.class);
    when(node.getSocketAddress()).thenAnswer(invocation -> address.get());

    request.setHandlingNode(node);
    address.set(second);

    assertThat(getter.getNetworkPeerAddress(request, null)).isEqualTo(first.getHostString());
    assertThat(getter.getNetworkPeerPort(request, null)).isEqualTo(first.getPort());
    verify(node).getSocketAddress();
  }

  @Test
  void severalHandlingNodesHaveNoNetworkPeer() throws UnknownHostException {
    SpymemcachedRequest request =
        request(asList(node("one.example", 11211), node("two.example", 11212)));
    InetSocketAddress firstPeer =
        new InetSocketAddress(InetAddress.getByAddress(new byte[] {10, 20, 30, 40}), 11211);
    InetSocketAddress secondPeer =
        new InetSocketAddress(InetAddress.getByAddress(new byte[] {10, 20, 30, 41}), 11212);
    request.setHandlingNode(memcachedNode(firstPeer));
    request.setHandlingNode(memcachedNode(secondPeer));

    assertThat(getter.getNetworkPeerSocketAddress(request, null)).isNull();
  }

  private static SpymemcachedRequest request(List<InetSocketAddress> nodes) {
    MemcachedConnection connection = mock(MemcachedConnection.class);
    SpymemcachedSingletons.setServerTarget(connection, nodes);
    return SpymemcachedRequest.create(connection, "asyncGet");
  }

  private static MemcachedNode memcachedNode(String host, int port) {
    return memcachedNode(node(host, port));
  }

  private static MemcachedNode memcachedNode(SocketAddress address) {
    MemcachedNode node = mock(MemcachedNode.class);
    when(node.getSocketAddress()).thenReturn(address);
    return node;
  }

  private void extractServerAttributes(AttributesBuilder attributes, SpymemcachedRequest request) {
    ServerAttributesExtractor.create(getter).onStart(attributes, Context.root(), request);
  }

  private static InetSocketAddress node(String host, int port) {
    return InetSocketAddress.createUnresolved(host, port);
  }
}
