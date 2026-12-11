/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v4_0;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpConnection;
import io.vertx.core.net.SocketAddress;
import org.junit.jupiter.api.Test;

class Vertx4HttpAttributesGetterTest {

  private final Vertx4HttpAttributesGetter getter = new Vertx4HttpAttributesGetter();
  private final HttpClientRequest request = mock(HttpClientRequest.class);
  private final HttpClientResponse response = mock(HttpClientResponse.class);

  @Test
  void peerAddressDoesNotAccessResponse() {
    HttpConnection connection = mock(HttpConnection.class);
    when(request.connection()).thenReturn(connection);
    when(connection.remoteAddress()).thenReturn(SocketAddress.inetSocketAddress(8080, "127.0.0.1"));

    assertThat(getter.getNetworkPeerAddress(request, response)).isEqualTo("127.0.0.1");
    assertThat(getter.getNetworkPeerPort(request, response)).isEqualTo(8080);
    verifyNoInteractions(response);
  }

  @Test
  void missingResponseOrConnection() {
    assertThat(getter.getNetworkPeerAddress(request, null)).isNull();
    assertThat(getter.getNetworkPeerPort(request, null)).isNull();
    verifyNoInteractions(request);

    assertThat(getter.getNetworkPeerAddress(request, response)).isNull();
    assertThat(getter.getNetworkPeerPort(request, response)).isNull();
    verifyNoInteractions(response);
  }

  @Test
  void missingRemoteAddress() {
    HttpConnection connection = mock(HttpConnection.class);
    when(request.connection()).thenReturn(connection);

    assertThat(getter.getNetworkPeerAddress(request, response)).isNull();
    assertThat(getter.getNetworkPeerPort(request, response)).isNull();
    verifyNoInteractions(response);
  }
}
