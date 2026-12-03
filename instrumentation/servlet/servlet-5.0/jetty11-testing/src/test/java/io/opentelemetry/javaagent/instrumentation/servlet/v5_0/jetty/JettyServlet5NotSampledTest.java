/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.jetty;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.util.concurrent.atomic.AtomicReference;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.eclipse.jetty.servlet.ServletHolder;
import org.junit.jupiter.api.Test;

class JettyServlet5NotSampledTest {

  private static final String TRACE_PARENT =
      "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-";

  private final AtomicReference<Object> buffer = new AtomicReference<>();

  @Test
  void requestBodyCaptureOnlyWhenSpanIsRecorded() throws Exception {
    assumeTrue(
        Boolean.getBoolean(
            "otel.instrumentation.servlet.experimental.capture-request-body.enabled"));

    Server server = new Server(new InetSocketAddress("localhost", 0));
    ServletContextHandler context = new ServletContextHandler(null, "/");
    context.addServlet(
        new ServletHolder(
            new HttpServlet() {
              @Override
              protected void doPost(HttpServletRequest req, HttpServletResponse resp)
                  throws IOException {
                req.getInputStream().readAllBytes();
                buffer.set(req.getAttribute("otel.request.body.buffer"));
              }
            }),
        "/*");
    server.setHandler(context);
    server.start();
    try {
      int port = ((ServerConnector) server.getConnectors()[0]).getLocalPort();

      post(port, "01");
      assertThat(buffer.get()).isNotNull();

      // the remote parent is not sampled, so the server span is not recorded
      post(port, "00");
      assertThat(buffer.get()).isNull();
    } finally {
      server.stop();
    }
  }

  private void post(int port, String flags) throws IOException {
    buffer.set(null);
    HttpURLConnection connection =
        (HttpURLConnection) new URL("http://localhost:" + port + "/").openConnection();
    connection.setRequestMethod("POST");
    connection.setRequestProperty("Content-Type", "application/json");
    connection.setRequestProperty("traceparent", TRACE_PARENT + flags);
    connection.setDoOutput(true);
    connection.getOutputStream().write("{}".getBytes(UTF_8));
    assertThat(connection.getResponseCode()).isEqualTo(200);
  }
}
