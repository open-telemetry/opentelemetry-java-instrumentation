/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0.undertow;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.bootstrap.servlet.ExperimentalSnippetHolder;
import io.undertow.Undertow;
import io.undertow.servlet.Servlets;
import io.undertow.servlet.api.DeploymentManager;
import io.undertow.servlet.util.ImmediateInstanceFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import javax.servlet.DispatcherType;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class UndertowSnippetResetTest {
  private static final String SNIPPET = "<script>console.log(hi)</script>";
  private static final String REPLACEMENT = "<head>replacement</head>";
  private static final int OLD_LENGTH = REPLACEMENT.length() + 5;

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  private final ResetServlet servlet = new ResetServlet();
  private Undertow server;
  private DeploymentManager deployment;
  private int port;

  @BeforeEach
  void setUp() throws ServletException {
    ExperimentalSnippetHolder.setSnippet(SNIPPET);
    deployment =
        Servlets.defaultContainer()
            .addDeployment(
                Servlets.deployment()
                    .setClassLoader(getClass().getClassLoader())
                    .setContextPath("/")
                    .setDeploymentName("snippet-reset.war")
                    .addServlet(
                        Servlets.servlet(
                                "reset",
                                ResetServlet.class,
                                new ImmediateInstanceFactory<>(servlet))
                            .addMapping("/reset")
                            .addMapping("/included")));
    deployment.deploy();
    server =
        Undertow.builder()
            .addHttpListener(0, "localhost")
            .setIoThreads(1)
            .setWorkerThreads(2)
            .setHandler(deployment.start())
            .build();
    server.start();
    port = ((InetSocketAddress) server.getListenerInfo().get(0).getAddress()).getPort();
  }

  @AfterEach
  void tearDown() throws ServletException {
    try {
      if (server != null) {
        server.stop();
      }
      if (deployment != null) {
        deployment.stop();
        deployment.undeploy();
      }
    } finally {
      ExperimentalSnippetHolder.setSnippet("");
    }
  }

  @Test
  void resetHidesEffectiveLengthWithoutAllowingInjection() throws Exception {
    String body = get("/reset?length=true");
    assertThat(servlet.lengthBeforeReset).isTrue();
    assertThat(servlet.lengthAfterReset).isFalse();
    assertThat(body).isEqualTo(REPLACEMENT);
    testing.waitForTraces(1);
  }

  @Test
  void includeResetClearsContentTypeHeaderButRetainsCachedType() throws Exception {
    String body = get("/reset");
    assertThat(servlet.typeHeaderBeforeReset).isTrue();
    assertThat(servlet.typeHeaderAfterReset).isFalse();
    assertThat(servlet.typeAfterReset).startsWith("text/html");
    assertThat(body).isEqualTo("<head>" + SNIPPET + "replacement</head>");
    testing.waitForTraces(1);
  }

  private String get(String path) throws IOException {
    HttpURLConnection connection =
        (HttpURLConnection) new URL("http://localhost:" + port + path).openConnection();
    connection.setReadTimeout(30_000);
    try {
      assertThat(connection.getResponseCode()).isEqualTo(200);
      try (InputStream input = connection.getInputStream();
          ByteArrayOutputStream output = new ByteArrayOutputStream()) {
        byte[] buffer = new byte[1024];
        int count;
        while ((count = input.read(buffer)) != -1) {
          output.write(buffer, 0, count);
        }
        assertThat(connection.getContentLengthLong()).isIn(-1L, (long) output.size());
        return new String(output.toByteArray(), UTF_8);
      }
    } finally {
      connection.disconnect();
    }
  }

  public static class ResetServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;

    volatile boolean lengthBeforeReset;
    volatile boolean lengthAfterReset;
    volatile boolean typeHeaderBeforeReset;
    volatile boolean typeHeaderAfterReset;
    volatile String typeAfterReset;

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException, ServletException {
      if (request.getDispatcherType() == DispatcherType.INCLUDE) {
        typeHeaderBeforeReset = response.containsHeader("Content-Type");
        response.reset();
        typeHeaderAfterReset = response.containsHeader("Content-Type");
        typeAfterReset = response.getContentType();
        return;
      }
      if (request.getParameter("length") != null) {
        response.setContentLength(OLD_LENGTH);
        response.setContentType("text/html");
        response.getOutputStream().write("<head>old".getBytes(UTF_8));
        lengthBeforeReset = response.containsHeader("Content-Length");
        response.reset();
        lengthAfterReset = response.containsHeader("Content-Length");
        response.setContentType("text/html");
      } else {
        response.setContentType("text/html");
        response.getOutputStream().write("<head>old".getBytes(UTF_8));
        request.getRequestDispatcher("/included").include(request, response);
      }
      response.getOutputStream().write(REPLACEMENT.getBytes(UTF_8));
    }
  }
}
