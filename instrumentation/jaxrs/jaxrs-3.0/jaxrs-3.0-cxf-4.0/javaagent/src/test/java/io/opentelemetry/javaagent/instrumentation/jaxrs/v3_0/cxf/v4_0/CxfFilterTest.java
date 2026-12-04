/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jaxrs.v3_0.cxf.v4_0;

import static io.opentelemetry.api.common.AttributeKey.booleanKey;
import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeName;
import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.CodeAttributes.CODE_FUNCTION_NAME;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;
import static java.util.Arrays.asList;
import static java.util.concurrent.TimeUnit.SECONDS;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.jaxrs.v3_0.JaxRsFilterTest;
import io.opentelemetry.instrumentation.jaxrs.v3_0.test.JaxRsTestResource;
import io.opentelemetry.instrumentation.jaxrs.v3_0.test.Resource;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import java.util.concurrent.CompletableFuture;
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
  private static final boolean EXPERIMENTAL_ATTRIBUTES =
      Boolean.getBoolean("otel.instrumentation.jaxrs.experimental-span-attributes");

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
    ContainerResponseFilter responseFilter =
        (requestContext, responseContext) -> {
          if ("response-filter".equals(requestContext.getUriInfo().getPath())) {
            try {
              requestContext.abortWith(Response.status(Status.FORBIDDEN).build());
            } catch (IllegalStateException ignored) {
              responseContext.getHeaders().putSingle("x-abort-rejected", "true");
            }
          }
        };
    serverFactory.setProviders(asList(simpleRequestFilter, prematchRequestFilter, responseFilter));
    serverFactory.setResourceClasses(
        asList(
            Resource.Test1.class,
            Resource.Test2.class,
            Resource.Test3.class,
            JaxRsTestResource.class,
            ResponseFilterResource.class,
            NestedResource.class));
    serverFactory.setAddress(buildAddress().toString());

    return serverFactory.create();
  }

  @Override
  protected void stopServer(Server server) {
    server.destroy();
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
    // The shared cases expect a filter span when controller telemetry is enabled.
    return false;
  }

  @Test
  void abortBeforeMatchingKeepsServerRoute() {
    setAbortStatus(false, true);
    AggregatedHttpResponse response =
        client.post(h1Address.resolve("/test2/hello/bob").toString(), "").aggregate().join();

    assertThat(response.status().code()).isEqualTo(Status.UNAUTHORIZED.getStatusCode());
    assertThat(response.contentUtf8()).isEqualTo("Aborted Prematch");
    // CXF uses a servlet mapping with Jetty 12, even when no JAX-RS method was matched.
    String fallbackRoute = testLatestDeps() ? "/*" : null;
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName(fallbackRoute == null ? "POST" : "POST " + fallbackRoute)
                .hasKind(SpanKind.SERVER)
                .hasNoParent()
                .hasAttribute(HTTP_RESPONSE_STATUS_CODE, (long) Status.UNAUTHORIZED.getStatusCode())
                .satisfies(data ->
                    assertThat(data.getAttributes().get(HTTP_ROUTE)).isEqualTo(fallbackRoute))));
  }

  @Test
  void rejectedAbortInResponseFilterDoesNotReportAnotherControllerSpan() {
    setAbortStatus(false, false);
    AggregatedHttpResponse response =
        client.get(h1Address.resolve("/response-filter").toString()).aggregate().join();

    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.contentUtf8()).isEqualTo("ok");
    assertThat(response.headers().get("x-abort-rejected")).isEqualTo("true");

    testing.waitAndAssertTraces(trace -> {
      Consumer<SpanDataAssert> serverSpan =
          span ->
              span.hasName("GET /response-filter")
                  .hasKind(SpanKind.SERVER)
                  .hasNoParent()
                  .hasAttribute(HTTP_ROUTE, "/response-filter")
                  .hasAttribute(HTTP_RESPONSE_STATUS_CODE, 200L);
      if (CONTROLLER_TELEMETRY_ENABLED) {
        trace.hasSpansSatisfyingExactly(
            serverSpan,
            span ->
                span.hasName("ResponseFilterResource.get")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .satisfies(hasScopeName("io.opentelemetry.jaxrs-annotations-3.0")));
      } else {
        trace.hasSpansSatisfyingExactly(serverSpan);
      }
    });
  }

  @Test
  void canceledAsyncResponse() throws Exception {
    setAbortStatus(false, false);
    JaxRsTestResource.resetBarrier();
    CompletableFuture<AggregatedHttpResponse> futureResponse =
        client.get(h1Address.resolve("/async?action=cancel").toString()).aggregate();
    JaxRsTestResource.awaitBarrier(10, SECONDS);
    AggregatedHttpResponse response = futureResponse.join();

    assertThat(response.status().code()).isEqualTo(Status.SERVICE_UNAVAILABLE.getStatusCode());
    testing.waitAndAssertTraces(trace -> {
      Consumer<SpanDataAssert> serverSpan =
          span ->
              span.hasName("GET /async")
                  .hasKind(SpanKind.SERVER)
                  .hasNoParent()
                  .hasAttribute(HTTP_ROUTE, "/async")
                  .hasAttribute(
                      HTTP_RESPONSE_STATUS_CODE, (long) Status.SERVICE_UNAVAILABLE.getStatusCode());
      if (CONTROLLER_TELEMETRY_ENABLED) {
        trace.hasSpansSatisfyingExactly(
            serverSpan,
            span ->
                span.hasName("JaxRsTestResource.asyncOp")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .satisfies(hasScopeName("io.opentelemetry.jaxrs-annotations-3.0"))
                    .hasAttributesSatisfyingExactly(
                        equalTo(CODE_FUNCTION_NAME, JaxRsTestResource.class.getName() + ".asyncOp"),
                        equalTo(
                            booleanKey("jaxrs.canceled"), EXPERIMENTAL_ATTRIBUTES ? true : null)));
      } else {
        trace.hasSpansSatisfyingExactly(serverSpan);
      }
    });
  }

  @Test
  void nestedRequestAbortUsesTerminalCxfControllerWithBothApis() throws ClassNotFoundException {
    Class.forName("javax.ws.rs.core.Response");
    Class.forName("javax.servlet.http.HttpServletRequest");
    setAbortStatus(true, false);
    AggregatedHttpResponse response =
        client.get(h1Address.resolve("/nested/123/detail").toString()).aggregate().join();

    assertThat(response.status().code()).isEqualTo(401);
    assertThat(response.contentUtf8()).isEqualTo("Aborted");
    testing.waitAndAssertTraces(trace -> {
      Consumer<SpanDataAssert> serverSpan =
          span ->
              span.hasName("GET /nested/{id}/detail")
                  .hasKind(SpanKind.SERVER)
                  .hasAttribute(HTTP_ROUTE, "/nested/{id}/detail");
      if (CONTROLLER_TELEMETRY_ENABLED) {
        trace.hasSpansSatisfyingExactly(
            serverSpan,
            span ->
                span.hasName("NestedResource.item")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .satisfies(hasScopeName("io.opentelemetry.jaxrs-annotations-3.0")),
            span ->
                span.hasName("NestedItem.detail")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .satisfies(hasScopeName("io.opentelemetry.jaxrs-3.0-cxf-4.0")));
      } else {
        trace.hasSpansSatisfyingExactly(serverSpan);
      }
    });
    testing.waitAndAssertMetrics(
        testLatestDeps() ? "io.opentelemetry.jetty-12.0" : "io.opentelemetry.jetty-11.0",
        metric ->
            metric
                .hasName("http.server.request.duration")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasAttribute(HTTP_ROUTE, "/nested/{id}/detail")
                        .hasAttribute(
                            HTTP_RESPONSE_STATUS_CODE, (long) Status.UNAUTHORIZED.getStatusCode())
                        .hasCount(1)));
  }

  @Override
  protected boolean runsOnServer() {
    return true;
  }

  @Path("/response-filter")
  public static class ResponseFilterResource {
    @GET
    public String get() {
      return "ok";
    }
  }

  @Path("/nested")
  public static class NestedResource {
    @Path("/{id}")
    public NestedItem item() {
      return new NestedItem();
    }
  }

  public static class NestedItem {
    @GET
    @Path("/detail")
    public String detail() {
      return "item";
    }
  }
}
