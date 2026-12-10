/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jaxrs.v2_0.cxf.v3_2;

import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;
import static java.util.Arrays.asList;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.jaxrs.v2_0.JaxRsFilterTest;
import io.opentelemetry.instrumentation.jaxrs.v2_0.test.Resource;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import java.util.function.Consumer;
import org.apache.cxf.endpoint.Server;
import org.apache.cxf.jaxrs.JAXRSServerFactoryBean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class CxfFilterTest extends JaxRsFilterTest<Server> {
  private static final boolean CONTROLLER_TELEMETRY_ENABLED =
      Boolean.getBoolean("otel.instrumentation.common.controller-telemetry.enabled");

  @RegisterExtension
  static final InstrumentationExtension testing = HttpServerInstrumentationExtension.forAgent();

  @BeforeAll
  void setUp() {
    startServer();
  }

  @AfterAll
  void cleanUp() {
    cleanupServer();
  }

  @Override
  protected Server setupServer() {
    JAXRSServerFactoryBean serverFactory = new JAXRSServerFactoryBean();
    serverFactory.setProviders(asList(simpleRequestFilter, prematchRequestFilter));
    serverFactory.setResourceClasses(
        asList(Resource.Test1.class, Resource.Test2.class, Resource.Test3.class));
    serverFactory.setAddress(buildAddress().toString());

    Server server = serverFactory.create();
    server.start();

    return server;
  }

  @Override
  protected void stopServer(Server server) {
    server.stop();
  }

  @Override
  protected String getContextPath() {
    return "";
  }

  @Override
  protected TestResponse makeRequest(String url) {
    AggregatedHttpResponse response =
        client.post(h1Address.resolve(url).toString(), "").aggregate().join();
    return new TestResponse(response.contentUtf8(), response.status().code());
  }

  @Override
  protected boolean testAbortPrematch() {
    return false;
  }

  @Test
  void matchedRequestAbortUsesCxfControllerWithBothApis() throws ClassNotFoundException {
    Class.forName("jakarta.ws.rs.core.Response");
    Class.forName("jakarta.servlet.http.HttpServletRequest");
    setAbortStatus(true, false);
    AggregatedHttpResponse response =
        client.post(h1Address.resolve("/test2/hello/bob").toString(), "").aggregate().join();

    assertThat(response.status().code()).isEqualTo(401);
    assertThat(response.contentUtf8()).isEqualTo("Aborted");
    testing.waitAndAssertTraces(trace -> {
      Consumer<SpanDataAssert> serverSpan =
          span ->
              span.hasName("POST /test2/hello/{name}")
                  .hasKind(SpanKind.SERVER)
                  .hasAttribute(HTTP_ROUTE, "/test2/hello/{name}");
      if (CONTROLLER_TELEMETRY_ENABLED) {
        trace.hasSpansSatisfyingExactly(
            serverSpan,
            span ->
                span.hasName("Test2.hello")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .satisfies(hasScopeName("io.opentelemetry.jaxrs-2.0-cxf-3.2")));
      } else {
        trace.hasSpansSatisfyingExactly(serverSpan);
      }
    });
  }

  @Override
  protected boolean runsOnServer() {
    return true;
  }
}
