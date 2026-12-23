/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20;

import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;
import static io.opentelemetry.semconv.UrlAttributes.URL_PATH;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerUsingTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import java.net.InetSocketAddress;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.servlet.CamelHttpTransportServlet;
import org.apache.camel.impl.DefaultCamelContext;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.eclipse.jetty.servlet.ServletHolder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ServletCamelTest extends AbstractHttpServerUsingTest<Server> {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpServerInstrumentationExtension.forAgent();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @Override
  protected Server setupServer() throws Exception {
    CamelContext camelContext = new DefaultCamelContext();
    cleanup.deferAfterAll(camelContext::stop);
    camelContext.addRoutes(
        new RouteBuilder() {
          @Override
          public void configure() {
            from("servlet:/hello?matchOnUriPrefix=true").setBody(constant("hello"));
          }
        });
    camelContext.start();

    Server server = new Server(new InetSocketAddress("localhost", port));
    cleanup.deferAfterAll(() -> stopServer(server));
    ServletContextHandler handler = new ServletContextHandler(null, getContextPath());
    handler.addServlet(
        new ServletHolder("CamelServlet", new CamelHttpTransportServlet()), "/services/*");
    server.setHandler(handler);
    server.start();
    return server;
  }

  @Override
  protected void stopServer(Server server) throws Exception {
    server.stop();
    server.destroy();
  }

  @Override
  protected String getContextPath() {
    return "/app";
  }

  @BeforeAll
  void setUp() {
    startServer();
  }

  @ParameterizedTest
  @CsvSource({
    "/app/services/hello, /app/services/hello, GET /app/services/hello",
    "/app/services/hello/123, /app/services/*, GET"
  })
  void usesMountedRouteOnlyForExactMatch(String path, String route, String camelSpanName) {
    assertThat(client.get(h1Address.resolve(path).toString()).aggregate().join().contentUtf8())
        .isEqualTo("hello");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("GET " + route)
                    .hasKind(SpanKind.SERVER)
                    .hasAttribute(HTTP_ROUTE, route)
                    .hasAttribute(URL_PATH, path),
            span ->
                span.hasName(camelSpanName)
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))));
  }
}
