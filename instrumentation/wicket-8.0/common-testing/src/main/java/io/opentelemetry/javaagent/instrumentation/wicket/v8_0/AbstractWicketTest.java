/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.wicket.v8_0;

import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerUsingTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

abstract class AbstractWicketTest<SERVER> extends AbstractHttpServerUsingTest<SERVER> {

  @RegisterExtension
  private static final InstrumentationExtension testing =
      HttpServerInstrumentationExtension.forAgent();

  @Override
  protected String getContextPath() {
    return "/jetty-context";
  }

  @BeforeAll
  void setup() {
    startServer();
  }

  @AfterAll
  void cleanUp() {
    cleanupServer();
  }

  @Test
  void homePageRedirect() {
    AggregatedHttpResponse response =
        client.get(h1Address.resolve("wicket-test/").toString()).aggregate().join();

    assertThat(response.status().code()).isEqualTo(302);
    assertThat(response.headers().get("location")).endsWith("/hello");

    String route = getContextPath() + "/wicket-test/hello.HelloPage";
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("GET " + route)
                    .hasAttribute(HTTP_ROUTE, route)
                    .hasNoParent()
                    .hasKind(SpanKind.SERVER),
            span ->
                span.hasName("Response.sendRedirect")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))));
  }

  @Test
  void mountedHomePage() {
    AggregatedHttpResponse response =
        client.get(h1Address.resolve("wicket-test/hello").toString()).aggregate().join();
    Document doc = Jsoup.parse(response.contentUtf8());

    assertThat(response.status().code()).isEqualTo(200);
    assertThat(doc.selectFirst("#message").text()).isEqualTo("Hello World!");
    assertServerRoute("hello");
  }

  private void assertServerRoute(String suffix) {
    String route = getContextPath() + "/wicket-test/" + suffix;
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET " + route)
                .hasAttribute(HTTP_ROUTE, route)
                .hasNoParent()
                .hasKind(SpanKind.SERVER)));
  }

  @ParameterizedTest
  @CsvSource({
    "exception, exception",
    "errors/123, errors/#{category}/${id}",
    "errors/runtime/456, errors/#{category}/${id}",
    "wrapped-errors/789, wrapped-errors/${id}"
  })
  void testException(String path, String mount) {
    AggregatedHttpResponse response =
        client.get(h1Address.resolve("wicket-test/" + path).toString()).aggregate().join();

    assertThat(response.status().code()).isEqualTo(500);

    String route = getContextPath() + "/wicket-test/" + mount;
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET " + route)
                .hasAttribute(HTTP_ROUTE, route)
                .hasKind(SpanKind.SERVER)
                .hasNoParent()
                .hasStatus(StatusData.error())
                .hasException(new Exception("test exception"))));
  }

  @ParameterizedTest
  @CsvSource({
    "resource, resource",
    "files/example, files/${name}",
    "wrapped-files/example, wrapped-files/${name}"
  })
  void testResource(String path, String mount) {
    AggregatedHttpResponse response =
        client.get(h1Address.resolve("wicket-test/" + path).toString()).aggregate().join();

    assertThat(response.status().code()).isEqualTo(200);
    assertThat(response.contentUtf8()).isEqualTo("hello resource");
    assertServerRoute(mount);
  }
}
