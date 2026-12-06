/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.jetty;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.bootstrap.servlet.ExperimentalSnippetHolder;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.servlet.FilterHolder;
import org.eclipse.jetty.servlet.ServletHolder;
import org.eclipse.jetty.webapp.WebAppClassLoader;
import org.eclipse.jetty.webapp.WebAppContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class JettySnippetLifetimeTest {
  private static final String SNIPPET = "<script>console.log(hi)</script>";
  private static final String HTML =
      "<html><head><title>Async</title></head><body>done</body></html>";
  private static final String EXPECTED =
      "<html><head>" + SNIPPET + "<title>Async</title></head><body>done</body></html>";

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  private Server server;
  private int port;

  @BeforeEach
  void setUp() throws Exception {
    ExperimentalSnippetHolder.setSnippet(SNIPPET);
    server = new Server(0);
    WebAppContext context = new WebAppContext();
    context.setContextPath("/");
    context.setResourceBase(".");
    WebAppClassLoader loader = new WebAppClassLoader(context);
    loader.addClassPath(
        JettySnippetLifetimeTest.class
            .getProtectionDomain()
            .getCodeSource()
            .getLocation()
            .toExternalForm());
    context.setClassLoader(loader);
    ServletHolder async = new ServletHolder();
    async.setClassName(
        "io.opentelemetry.javaagent.instrumentation.servlet.v5_0.jetty.fixture.AsyncSnippetServlet");
    async.setAsyncSupported(true);
    context.addServlet(async, "/*");
    FilterHolder filter =
        new FilterHolder(
            Class.forName("test.jetty.DispatchFilter")
                .asSubclass(Filter.class)
                .getConstructor()
                .newInstance());
    filter.setAsyncSupported(true);
    context.addFilter(filter, "/initial/*", EnumSet.of(DispatcherType.REQUEST));
    context.addFilter(
        "test.jetty.ForwardSnippetFilter", "/forward-target", EnumSet.of(DispatcherType.FORWARD));
    context.addServlet(ForwardServlet.class, "/forward");
    context.addServlet(new ServletHolder(new ReuseServlet()), "/reuse/*");
    server.setHandler(context);
    server.start();
    port = ((ServerConnector) server.getConnectors()[0]).getLocalPort();
  }

  @AfterEach
  void tearDown() throws Exception {
    ExperimentalSnippetHolder.setSnippet("");
    if (server != null) {
      server.stop();
      server.destroy();
    }
    ReuseServlet.stream = null;
  }

  @Test
  void reusedConnectionStreamDoesNotInterfereWithWriter() throws Exception {
    try (Socket socket = connect()) {
      BufferedInputStream input = new BufferedInputStream(socket.getInputStream());
      send(socket, "/reuse/plain", false);
      Response plain = readFixedResponse(input);
      send(socket, "/reuse/html", true);
      Response html = readFixedResponse(input);
      assertThat(plain.body).isEqualTo("plain");
      assertThat(plain.headers.get("content-length")).isEqualTo("5");
      assertThat(plain.headers.get("x-remote-port"))
          .isNotNull()
          .isEqualTo(html.headers.get("x-remote-port"));
      assertThat(html.headers.get("x-same-stream")).isEqualTo("true");
      assertHtml(html);
      assertThat(input.read()).isEqualTo(-1);
    }
    testing.waitForTraces(2);
  }

  @Test
  void savedStreamWorksAcrossAsyncDispatchAndClassLoaders() throws Exception {
    assertAsync("/initial/saved");
  }

  @Test
  void reacquiredStreamWorksAcrossAsyncDispatchAndClassLoaders() throws Exception {
    assertAsync("/initial/reacquire");
  }

  @Test
  void forwardFilterReplacesBodyAcrossClassLoaders() throws Exception {
    try (Socket socket = connect()) {
      BufferedInputStream input = new BufferedInputStream(socket.getInputStream());
      send(socket, "/forward", true);
      Response response = readFixedResponse(input);
      assertThat(response.headers.get("x-different-dispatcher-loader")).isEqualTo("true");
      assertThat(response.body)
          .isEqualTo("<html><head>" + SNIPPET + "</head><body>Forwarded</body></html>")
          .containsOnlyOnce(SNIPPET);
    }
    testing.waitForTraces(1);
  }

  private void assertAsync(String path) throws Exception {
    Response response;
    try (Socket socket = connect()) {
      BufferedInputStream input = new BufferedInputStream(socket.getInputStream());
      send(socket, path, true);
      response = readFixedResponse(input);
      assertThat(input.read()).isEqualTo(-1);
    }
    assertThat(response.headers.get("x-same-wrapper-name")).isEqualTo("true");
    assertThat(response.headers.get("x-wrapper-name"))
        .isEqualTo(
            "io.opentelemetry.javaagent.instrumentation.servlet.v5_0.snippet.Servlet5SnippetInjectingResponseWrapper");
    assertThat(response.headers.get("x-different-wrapper-loaders")).isEqualTo("true");
    assertThat(response.headers.get("x-different-application-loaders")).isEqualTo("true");
    if (path.endsWith("/reacquire")) {
      assertThat(response.headers.get("x-same-stream")).isEqualTo("true");
    }
    assertHtml(response);
    testing.waitForTraces(1);
  }

  private static void assertHtml(Response response) {
    assertThat(response.body).isEqualTo(EXPECTED).containsOnlyOnce(SNIPPET);
    assertThat(response.headers.get("content-length"))
        .isEqualTo(Integer.toString(EXPECTED.getBytes(UTF_8).length));
  }

  private Socket connect() throws IOException {
    Socket socket = new Socket();
    try {
      socket.connect(new InetSocketAddress("localhost", port), 30_000);
      socket.setSoTimeout(30_000);
      return socket;
    } catch (IOException e) {
      socket.close();
      throw e;
    }
  }

  private static void send(Socket socket, String path, boolean close) throws IOException {
    String request =
        "GET "
            + path
            + " HTTP/1.1\r\nHost: localhost\r\n"
            + (close ? "Connection: close\r\n" : "")
            + "\r\n";
    socket.getOutputStream().write(request.getBytes(UTF_8));
  }

  private static Response readFixedResponse(BufferedInputStream input) throws IOException {
    assertThat(readLine(input)).startsWith("HTTP/1.1 200");
    Map<String, String> headers = new HashMap<>();
    String line = readLine(input);
    while (!line.isEmpty()) {
      int separator = line.indexOf(':');
      assertThat(separator).isGreaterThan(0);
      headers.put(
          line.substring(0, separator).toLowerCase(Locale.ROOT),
          line.substring(separator + 1).trim());
      line = readLine(input);
    }
    assertThat(headers).containsKey("content-length");
    int length = Integer.parseInt(headers.get("content-length"));
    assertThat(length).isBetween(0, 4096);
    byte[] body = new byte[length];
    int offset = 0;
    while (offset < length) {
      int count = input.read(body, offset, length - offset);
      if (count < 0) {
        throw new IOException("Unexpected end of response");
      }
      offset += count;
    }
    return new Response(headers, new String(body, UTF_8));
  }

  private static String readLine(BufferedInputStream input) throws IOException {
    ByteArrayOutputStream line = new ByteArrayOutputStream();
    int value;
    while ((value = input.read()) != -1 && value != '\n') {
      if (value != '\r') {
        line.write(value);
      }
    }
    if (value == -1) {
      throw new IOException("Unexpected end of headers");
    }
    return new String(line.toByteArray(), UTF_8);
  }

  private static class Response {
    private final Map<String, String> headers;
    private final String body;

    private Response(Map<String, String> headers, String body) {
      this.headers = headers;
      this.body = body;
    }
  }

  public static class ForwardServlet extends HttpServlet {
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException, ServletException {
      response.setContentType("text/html;charset=UTF-8");
      response.getWriter().write("<html><head>Discard this body");
      RequestDispatcher dispatcher = request.getRequestDispatcher("/forward-target");
      request.setAttribute("dispatcherClass", dispatcher.getClass());
      dispatcher.forward(request, response);
    }
  }

  public static class ReuseServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;
    private static Object stream;

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      response.setHeader("X-Remote-Port", Integer.toString(request.getRemotePort()));
      if (request.getPathInfo().equals("/plain")) {
        response.setContentType("text/plain");
        response.setContentLength(5);
        stream = response.getOutputStream();
        response.getOutputStream().write("plain".getBytes(UTF_8));
      } else {
        response.setHeader(
            "X-Same-Stream",
            Boolean.toString(
                stream == Request.getBaseRequest(request).getResponse().getHttpOutput()));
        response.setContentType("text/html;charset=UTF-8");
        response.getWriter().write(HTML);
      }
    }
  }
}
