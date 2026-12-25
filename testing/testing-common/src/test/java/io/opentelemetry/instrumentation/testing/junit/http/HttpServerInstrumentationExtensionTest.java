/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit.http;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HttpServerInstrumentationExtensionTest {

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void usesBoundPortForAddresses(boolean useEphemeralPort) throws Exception {
    TestServer test = new TestServer(useEphemeralPort);
    ExtensionContext context = mock(ExtensionContext.class);
    when(context.getRequiredTestInstance()).thenReturn(test);
    InstrumentationExtension extension = HttpServerInstrumentationExtension.forLibrary();
    extension.beforeAll(context);
    try {
      test.startServer();

      assertThat(test.port).isPositive();
      assertThat(test.address.toString()).isEqualTo("http://localhost:" + test.port + "/context/");
      assertThat(test.h1Address.toString()).isEqualTo("h1c://localhost:" + test.port + "/context/");
      try (Socket client = new Socket()) {
        client.connect(new InetSocketAddress(test.address.getHost(), test.address.getPort()), 5000);
        assertThat(client.isConnected()).isTrue();
      }
    } finally {
      try {
        test.cleanupServer();
      } finally {
        extension.afterAll(context);
      }
    }
  }

  private static class TestServer extends AbstractHttpServerUsingTest<ServerSocket> {
    private final boolean useEphemeralPort;

    private TestServer(boolean useEphemeralPort) {
      this.useEphemeralPort = useEphemeralPort;
    }

    @Override
    protected boolean useEphemeralPort() {
      return useEphemeralPort;
    }

    @Override
    protected ServerSocket setupServer() throws IOException {
      if (useEphemeralPort) {
        assertThat(port).isZero();
        assertThat(address).isNull();
        assertThat(h1Address).isNull();
      } else {
        assertThat(port).isPositive();
        assertThat(address.getPort()).isEqualTo(port);
        assertThat(h1Address.getPort()).isEqualTo(port);
      }
      ServerSocket server = new ServerSocket(port);
      port = server.getLocalPort();
      return server;
    }

    @Override
    protected void stopServer(ServerSocket server) throws IOException {
      server.close();
    }

    @Override
    protected String getContextPath() {
      return "/context";
    }
  }
}
