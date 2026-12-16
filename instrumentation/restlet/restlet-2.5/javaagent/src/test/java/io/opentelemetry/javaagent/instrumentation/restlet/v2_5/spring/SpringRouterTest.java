/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.restlet.v2_5.spring;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.restlet.v2_5.spring.AbstractSpringServerTest;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerTestOptions;
import io.opentelemetry.testing.internal.armeria.common.HttpStatus;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.restlet.Request;
import org.restlet.Response;
import org.restlet.Restlet;
import org.restlet.data.Status;

class SpringRouterTest extends AbstractSpringServerTest {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpServerInstrumentationExtension.forAgent();

  @ParameterizedTest
  @CsvSource({"/unmatched,", "/items/42, /items/{id}"})
  void routeForNotFound(String path, String route) {
    assertThat(client.get(h1Address.resolve(path).toString()).aggregate().join().status())
        .isEqualTo(HttpStatus.NOT_FOUND);

    testing()
        .waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasKind(SpanKind.SERVER)
                    .hasName(route == null ? "GET" : "GET " + route)
                    .hasAttributesSatisfying(
                        attrs -> assertThat(attrs.get(HTTP_ROUTE)).isEqualTo(route))));
  }

  @Override
  protected void setupRouting() {
    router.attach(
        "/items/{id}",
        new Restlet() {
          @Override
          public void handle(Request request, Response response) {
            response.setStatus(Status.CLIENT_ERROR_NOT_FOUND);
          }
        });
    super.setupRouting();
  }

  @Override
  protected void configure(HttpServerTestOptions options) {
    super.configure(options);
    options.setHasResponseCustomizer(endpoint -> true);
  }

  @Override
  protected String getConfigurationName() {
    return "springRouterConf.xml";
  }
}
