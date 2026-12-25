/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit.http;

import io.opentelemetry.instrumentation.testing.InstrumentationTestRunner;
import io.opentelemetry.testing.internal.armeria.client.WebClient;
import java.net.URI;
import java.net.URISyntaxException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class AbstractHttpServerUsingTest<SERVER> {
  private static final Logger logger = LoggerFactory.getLogger(AbstractHttpServerUsingTest.class);

  public static final String TEST_CLIENT_IP = "1.1.1.1";
  public static final String TEST_USER_AGENT = "test-user-agent";

  InstrumentationTestRunner testing;
  private SERVER server;
  public WebClient client;
  WebClient clientWithoutForwardedFor;
  public int port;
  public URI address;
  public URI h1Address;

  protected abstract SERVER setupServer() throws Exception;

  protected abstract void stopServer(SERVER server) throws Exception;

  /**
   * Override to bind to port {@code 0}. {@link #setupServer()} must wait for binding to complete and
   * set {@link #port} to the actual bound port before returning. Addresses are then built after setup,
   * rather than being available during setup.
   */
  protected boolean useEphemeralPort() {
    return false;
  }

  protected InstrumentationTestRunner testing() {
    return testing;
  }

  protected void startServer() {
    if (!useEphemeralPort()) {
      updateAddress(address == null ? buildAddress() : address);
    }

    try {
      server = setupServer();
    } catch (Exception e) {
      throw new IllegalStateException("Failed to start server", e);
    }
    if (useEphemeralPort()) {
      updateAddress(buildAddress());
    }
    if (server != null) {
      logger.info(
          getClass().getName()
              + " http server started at: http://localhost:"
              + port
              + getContextPath());
    }
  }

  private void updateAddress(URI address) {
    this.address = address;
    h1Address = toUri(address.toString().replace("http://", "h1c://"));
  }

  protected abstract String getContextPath();

  protected void cleanupServer() {
    if (server == null) {
      logger.info(getClass().getName() + " can't stop null server");
      return;
    }
    try {
      stopServer(server);
    } catch (Exception e) {
      throw new IllegalStateException("Failed to stop server", e);
    }
    server = null;
    logger.info(getClass().getName() + " http server stopped at: http://localhost:" + port + "/");
  }

  protected URI buildAddress() {
    return toUri("http://localhost:" + port + getContextPath() + "/");
  }

  private static URI toUri(String string) {
    try {
      return new URI(string);
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }

  @BeforeEach
  void verifyExtension() {
    if (testing == null) {
      throw new AssertionError(
          "Subclasses of AbstractHttpServerUsingTest must register HttpServerInstrumentationExtension");
    }
  }

  protected String resolveAddress(ServerEndpoint uri) {
    return resolveAddress(uri, "h1c://");
  }

  protected String resolveAddress(ServerEndpoint uri, String protocolPrefix) {
    String url = uri.resolvePath(address).toString();
    // Force HTTP/1 via h1c so upgrade requests don't show up as traces
    url = url.replace("http://", protocolPrefix);
    if (uri.getQuery() != null) {
      url += "?" + uri.getQuery();
    }
    return url;
  }

  void setTesting(
      InstrumentationTestRunner testing,
      WebClient client,
      WebClient clientWithoutForwardedFor,
      int port) {
    setTesting(testing, client, clientWithoutForwardedFor, port, null);
  }

  void setTesting(
      InstrumentationTestRunner testing,
      WebClient client,
      WebClient clientWithoutForwardedFor,
      int port,
      URI address) {
    this.testing = testing;
    this.client = client;
    this.clientWithoutForwardedFor = clientWithoutForwardedFor;
    this.port = port;
    this.address = address;
  }
}
