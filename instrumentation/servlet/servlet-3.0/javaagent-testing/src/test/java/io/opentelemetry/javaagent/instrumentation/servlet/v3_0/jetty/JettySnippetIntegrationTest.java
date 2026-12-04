/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0.jetty;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.bootstrap.servlet.ExperimentalSnippetHolder;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.lang.reflect.Field;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.EnumSet;
import java.util.Locale;
import javax.servlet.AsyncContext;
import javax.servlet.DispatcherType;
import javax.servlet.Filter;
import javax.servlet.FilterChain;
import javax.servlet.FilterConfig;
import javax.servlet.Servlet;
import javax.servlet.ServletException;
import javax.servlet.ServletOutputStream;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.ServletResponseWrapper;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.servlet.FilterHolder;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.eclipse.jetty.servlet.ServletHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class JettySnippetIntegrationTest {
  private static final String SNIPPET = "<script>console.log(hi)</script>";
  private static final String HTML =
      "<html><head><title>Test</title></head><body>done</body></html>";
  private static final String ASYNC_HTML =
      "<html><head><title>Async</title></head><body>done</body></html>";
  private static final String REPLACEMENT = HTML.replace("<head>", "######");
  private static final String PADDING = "xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx";
  private static final String INCLUDE_LENGTH = "org.eclipse.jetty.server.include.Content-Length";

  @RegisterExtension
  private static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  private Server server;
  private URLClassLoader loader;
  private int port;
  private volatile Object firstStream;
  private volatile Object writerStream;

  @BeforeEach
  void setUp() throws Exception {
    ExperimentalSnippetHolder.setSnippet(SNIPPET);
    server = new Server(new InetSocketAddress("localhost", 0));
    ServletContextHandler context = new ServletContextHandler(server, "/");
    context.addServlet(new ServletHolder(new ReuseServlet()), "/reuse/*");
    ServletHolder include = new ServletHolder(new IncludeServlet());
    include.setAsyncSupported(true);
    context.addServlet(include, "/include");
    context.addServlet(new ServletHolder(new IncludeTarget()), "/included");

    URL classes = IsolatedAsyncServlet.class.getProtectionDomain().getCodeSource().getLocation();
    loader =
        new URLClassLoader(new URL[] {classes}, getClass().getClassLoader()) {
          @Override
          protected synchronized Class<?> loadClass(String name, boolean resolve)
              throws ClassNotFoundException {
            if (name.equals(IsolatedAsyncServlet.class.getName())) {
              Class<?> loaded = findLoadedClass(name);
              if (loaded == null) {
                loaded = findClass(name);
              }
              if (resolve) {
                resolveClass(loaded);
              }
              return loaded;
            }
            return super.loadClass(name, resolve);
          }
        };
    Servlet servlet =
        (Servlet)
            loader
                .loadClass(IsolatedAsyncServlet.class.getName())
                .getDeclaredConstructor()
                .newInstance();
    ServletHolder holder = new ServletHolder(servlet);
    holder.setAsyncSupported(true);
    context.addServlet(holder, "/async/*");
    FilterHolder filter = new FilterHolder(new DispatchFilter());
    filter.setAsyncSupported(true);
    context.addFilter(filter, "/async/filter", EnumSet.of(DispatcherType.REQUEST));
    server.start();
    Object connector = server.getConnectors()[0];
    port = (int) connector.getClass().getMethod("getLocalPort").invoke(connector);
  }

  @AfterEach
  void tearDown() throws Exception {
    try {
      if (server != null) {
        server.stop();
        server.destroy();
      }
    } finally {
      try {
        if (loader != null) {
          loader.close();
        }
      } finally {
        ExperimentalSnippetHolder.setSnippet("");
      }
    }
  }

  @Test
  void reusedOutputStreamDoesNotCorruptFollowingWriter() throws Exception {
    try (Socket socket = new Socket("localhost", port)) {
      socket.setSoTimeout(30_000);
      BufferedInputStream input = new BufferedInputStream(socket.getInputStream());
      socket
          .getOutputStream()
          .write("GET /reuse/plain HTTP/1.1\r\nHost: localhost\r\n\r\n".getBytes(UTF_8));
      assertThat(readFixedResponse(input)).isEqualTo("plain");
      socket
          .getOutputStream()
          .write(
              "GET /reuse/html HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"
                  .getBytes(UTF_8));
      String html = readFixedResponse(input);
      assertThat(html).isEqualTo(HTML.replace("<head>", "<head>" + SNIPPET));
      assertThat(html).containsOnlyOnce(SNIPPET);
      assertThat(input.read()).isEqualTo(-1);
      assertThat(firstStream).isNotNull().isSameAs(writerStream);
    }
    testing.waitForTraces(2);
  }

  @Test
  void savedStreamWorksAfterAsyncDispatch() throws Exception {
    assertAsync("/async/start");
  }

  @Test
  void streamReacquiredAcrossHelperClassLoaders() throws Exception {
    assertAsync("/async/filter");
  }

  @Test
  void fixedLengthHeadSplitAcrossAsyncInclude() throws Exception {
    assertFixedInclude("/include", HTML.replace("<head>", "<head>" + SNIPPET));
  }

  @Test
  void prefixedAddHeaderOnlyRedeclaresContentLengthOnJetty8() throws Exception {
    assertFixedInclude(
        "/include?redeclare=true",
        Server.getVersion().startsWith("8.") ? REPLACEMENT + PADDING : REPLACEMENT);
  }

  private void assertFixedInclude(String path, String expected) throws Exception {
    try (Socket socket = new Socket("localhost", port)) {
      socket.setSoTimeout(30_000);
      BufferedInputStream input = new BufferedInputStream(socket.getInputStream());
      socket
          .getOutputStream()
          .write(
              ("GET " + path + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n")
                  .getBytes(UTF_8));
      assertThat(readFixedResponse(input)).isEqualTo(expected);
      assertThat(input.read()).isEqualTo(-1);
    }
    testing.waitForTraces(1);
  }

  private void assertAsync(String path) throws Exception {
    HttpURLConnection connection =
        (HttpURLConnection) new URL("http://localhost:" + port + path).openConnection();
    connection.setReadTimeout(30_000);
    assertThat(connection.getResponseCode()).isEqualTo(200);
    int contentLength = connection.getContentLength();
    byte[] body;
    try (InputStream input = connection.getInputStream();
        ByteArrayOutputStream output = new ByteArrayOutputStream()) {
      byte[] buffer = new byte[1024];
      int count;
      while ((count = input.read(buffer)) != -1) {
        output.write(buffer, 0, count);
      }
      body = output.toByteArray();
    } finally {
      connection.disconnect();
    }
    String actual = new String(body, UTF_8);
    assertThat(actual).isEqualTo(ASYNC_HTML.replace("<head>", "<head>" + SNIPPET));
    assertThat(actual).containsOnlyOnce(SNIPPET);
    if (contentLength >= 0) {
      assertThat(contentLength).isEqualTo(body.length);
    }
    testing.waitForTraces(1);
  }

  private static String readFixedResponse(BufferedInputStream input) throws IOException {
    assertThat(readLine(input)).startsWith("HTTP/1.1 200");
    int length = -1;
    String line = readLine(input);
    while (!line.isEmpty()) {
      if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
        length = Integer.parseInt(line.substring(line.indexOf(':') + 1).trim());
      }
      line = readLine(input);
    }
    assertThat(length).isGreaterThanOrEqualTo(0);
    byte[] body = new byte[length];
    int offset = 0;
    while (offset < length) {
      int count = input.read(body, offset, length - offset);
      if (count < 0) {
        throw new IOException("Unexpected end of response");
      }
      offset += count;
    }
    return new String(body, UTF_8);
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

  class ReuseServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      if ("/plain".equals(request.getPathInfo())) {
        response.setContentType("text/plain;charset=UTF-8");
        response.setContentLength(5);
        firstStream = response.getOutputStream();
        ((ServletOutputStream) firstStream).write("plain".getBytes(UTF_8));
      } else {
        response.setContentType("text/html;charset=UTF-8");
        response.setContentLength(HTML.getBytes(UTF_8).length);
        PrintWriter writer = response.getWriter();
        try {
          writerStream = underlyingStream(response);
        } catch (ReflectiveOperationException e) {
          throw new IOException(e);
        }
        writer.write(HTML);
      }
    }
  }

  static class IncludeServlet extends HttpServlet {
    private static final long serialVersionUID = 1L;

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException, ServletException {
      if (request.getDispatcherType() == DispatcherType.REQUEST) {
        response.setContentType("text/html;charset=UTF-8");
        response.setContentLength(HTML.length());
        if ("true".equals(request.getParameter("redeclare"))) {
          response.getWriter().write("<head>");
          AsyncContext async = request.startAsync();
          HttpServletResponse raw = (HttpServletResponse) async.getResponse();
          request.getRequestDispatcher("/included").include(request, raw);
          raw.resetBuffer();
          response.getWriter().write(REPLACEMENT);
          if (Server.getVersion().startsWith("8.")) {
            response.getWriter().write(PADDING);
          }
          async.complete();
          return;
        }
        response.getOutputStream().write(HTML.substring(0, 9).getBytes(UTF_8));
        request.startAsync().dispatch("/include");
      } else {
        request.getRequestDispatcher("/included").include(request, response);
      }
    }
  }

  static class IncludeTarget extends HttpServlet {
    private static final long serialVersionUID = 1L;

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      if ("true".equals(request.getParameter("redeclare"))) {
        response.addHeader(INCLUDE_LENGTH, response.getHeader("Content-Length"));
        return;
      }
      response.getOutputStream().write(HTML.substring(9).getBytes(UTF_8));
    }
  }

  private static Object underlyingStream(ServletResponse response)
      throws ReflectiveOperationException {
    while (response instanceof ServletResponseWrapper) {
      response = ((ServletResponseWrapper) response).getResponse();
    }
    try {
      return response.getClass().getMethod("getHttpOutput").invoke(response);
    } catch (NoSuchMethodException ignored) {
      Field connection = response.getClass().getDeclaredField("_connection");
      connection.setAccessible(true);
      Object value = connection.get(response);
      return value.getClass().getMethod("getOutputStream").invoke(value);
    }
  }

  static class DispatchFilter implements Filter {
    @Override
    public void init(FilterConfig config) {}

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
        throws IOException {
      response.setContentType("text/html;charset=UTF-8");
      response.getOutputStream();
      request.setAttribute("test.initial-wrapper", response.getClass());
      request.startAsync().dispatch("/async/reacquire");
    }

    @Override
    public void destroy() {}
  }
}
