/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vaadin.v14_2;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.CodeAttributes.CODE_FUNCTION_NAME;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpRequest;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import io.opentelemetry.testing.internal.armeria.common.HttpData;
import io.opentelemetry.testing.internal.armeria.common.HttpHeaderNames;
import io.opentelemetry.testing.internal.armeria.common.HttpMethod;
import io.opentelemetry.testing.internal.armeria.common.MediaType;
import io.opentelemetry.testing.internal.armeria.common.RequestHeaders;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import test.vaadin.MainView;

public abstract class AbstractVaadin14Test extends AbstractVaadinTest {

  @ParameterizedTest
  @CsvSource({
    "main, /main, /main",
    "home, /home, /home",
    "customers/123, /*, /customers/:___url_parameter",
    "customers/456, /*, /customers/:___url_parameter",
    "clients/123, /*, /clients/:___url_parameter"
  })
  void processInitialRouteAndClientEvent(String path, String legacyRoute, String template) {
    AggregatedHttpResponse initialResponse =
        client.get(h1Address.resolve(path).toString()).aggregate().join();
    assertThat(initialResponse.status().code()).isEqualTo(200);
    String setCookie = initialResponse.headers().get(HttpHeaderNames.SET_COOKIE);
    String sessionCookie = setCookie.substring(0, setCookie.indexOf(';'));
    assertThat(MainView.getButtonNodeId()).isGreaterThanOrEqualTo(0);
    assertThat(MainView.getUiId()).isGreaterThanOrEqualTo(0);
    assertThat(MainView.getCsrfToken()).isNotEmpty();
    assertFirstRequest(
        HttpMethod.GET, getContextPath() + (testLatestDeps() ? template : legacyRoute));

    testing.clearData();
    String body =
        "{\"csrfToken\":\""
            + MainView.getCsrfToken()
            + "\",\"rpc\":[{\"type\":\"event\",\"node\":"
            + MainView.getButtonNodeId()
            + ",\"event\":\"click\"}],\"syncId\":0,\"clientId\":0}";
    AggregatedHttpRequest uidlRequest =
        AggregatedHttpRequest.of(
            RequestHeaders.builder(
                    HttpMethod.POST,
                    h1Address.resolve(path + "?v-r=uidl&v-uiId=" + MainView.getUiId()).toString())
                .set(HttpHeaderNames.COOKIE, sessionCookie)
                .contentType(MediaType.JSON_UTF_8)
                .build(),
            HttpData.ofUtf8(body));
    AggregatedHttpResponse eventResponse = client.execute(uidlRequest).aggregate().join();
    assertThat(eventResponse.status().code()).isEqualTo(200);
    assertThat(eventResponse.contentUtf8()).contains("Other view");
    assertClientEvent();
  }

  @Test
  void processRestoredSessionAlias() {
    assumeTrue(testLatestDeps());

    AggregatedHttpResponse setupResponse =
        client.get(h1Address.resolve("restore-session-routes").toString()).aggregate().join();
    assertThat(setupResponse.status().code()).isEqualTo(200);
    String setCookie = setupResponse.headers().get(HttpHeaderNames.SET_COOKIE);
    String sessionCookie = setCookie.substring(0, setCookie.indexOf(';'));
    assertFirstRequest(HttpMethod.GET, getContextPath() + "/restore-session-routes");
    testing.clearData();

    AggregatedHttpRequest request =
        AggregatedHttpRequest.of(
            RequestHeaders.builder(
                    HttpMethod.GET, h1Address.resolve("session-clients/123").toString())
                .set(HttpHeaderNames.COOKIE, sessionCookie)
                .build());
    AggregatedHttpResponse response = client.execute(request).aggregate().join();
    assertThat(response.status().code()).isEqualTo(200);
    assertFirstRequest(HttpMethod.GET, getContextPath() + "/session-clients/:id");
  }

  @ParameterizedTest
  @EnumSource(
      value = HttpMethod.class,
      names = {"HEAD", "POST"})
  void processDirectPageLoad(HttpMethod method) {
    AggregatedHttpRequest request =
        AggregatedHttpRequest.of(method, h1Address.resolve("main").toString());
    AggregatedHttpResponse response = client.execute(request).aggregate().join();
    assertThat(response.status().code()).isEqualTo(200);
    assertFirstRequest(method, getContextPath() + "/main");
  }

  private static void assertFirstRequest(HttpMethod method, String route) {
    await()
        .untilAsserted(() -> {
          List<List<SpanData>> traces = testing.waitForTraces(1);
          assertThat(traces.get(0))
              .satisfies(spans -> {
                assertThat(spans.get(0))
                    .hasName(method + " " + route)
                    .hasAttribute(HTTP_ROUTE, route)
                    .hasNoParent()
                    .hasKind(SpanKind.SERVER);
                if (controllerTelemetryEnabled()) {
                  assertThat(spans.get(1))
                      .hasName("SpringVaadinServletService.handleRequest")
                      .hasParent(spans.get(0))
                      .hasKind(SpanKind.INTERNAL);
                  // we don't assert all the handler spans as these vary between
                  // vaadin versions
                  assertThat(spans.get(spans.size() - 1))
                      .hasName("BootstrapHandler.handleRequest")
                      .hasParent(spans.get(1))
                      .hasKind(SpanKind.INTERNAL);
                } else {
                  assertNoControllerSpans(spans);
                }
              });
        });
  }

  private void assertClientEvent() {
    await()
        .untilAsserted(() -> {
          List<List<SpanData>> traces = testing.waitForTraces(1);
          List<SpanData> spans = traces.get(0);
          assertThat(spans.get(0))
              .hasName("POST " + getContextPath() + "/*")
              .hasAttribute(HTTP_ROUTE, getContextPath() + "/*")
              .hasNoParent()
              .hasKind(SpanKind.SERVER);
          if (controllerTelemetryEnabled()) {
            assertThat(spans.get(1))
                .hasName("SpringVaadinServletService.handleRequest")
                .hasParent(spans.get(0))
                .hasKind(SpanKind.INTERNAL);
            assertThat(spans.get(spans.size() - 2))
                .hasName("UidlRequestHandler.handleRequest")
                .hasParent(spans.get(1))
                .hasKind(SpanKind.INTERNAL);
            assertThat(spans.get(spans.size() - 1))
                .hasName("EventRpcHandler.handle/click")
                .hasParent(spans.get(spans.size() - 2))
                .hasKind(SpanKind.INTERNAL)
                .hasAttributesSatisfyingExactly(
                    equalTo(
                        CODE_FUNCTION_NAME,
                        "com.vaadin.flow.server.communication.rpc.EventRpcHandler.handle"));
          } else {
            assertNoControllerSpans(spans);
          }
        });
  }
}
