/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jetty.v12_0;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.testing.common.TestAgentListenerAccess;
import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.HttpConfiguration;
import org.eclipse.jetty.server.HttpConnectionFactory;
import org.eclipse.jetty.server.LocalConnector;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Response;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.util.Callback;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class Jetty12CustomizedRequestTest {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void endsSpanWhenReadOnlyRequestRejectsStreamWrapper() throws Exception {
    HttpConfiguration config = new HttpConfiguration();
    config.addCustomizer((request, responseHeaders) -> Request.asReadOnly(request));
    Server server = new Server();
    LocalConnector connector = new LocalConnector(server, new HttpConnectionFactory(config));
    server.addConnector(connector);
    server.setHandler(
        new Handler.Abstract() {
          @Override
          public boolean handle(Request request, Response response, Callback callback) {
            callback.succeeded();
            return true;
          }
        });
    try {
      server.start();
      assertThat(connector.getResponse("GET / HTTP/1.1\r\nHost: localhost\r\n\r\n"))
          .startsWith("HTTP/1.1 200 ");
      assertThat(TestAgentListenerAccess.getAndResetAdviceFailureCount()).isEqualTo(1);
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(span ->
              span.hasName("GET")
                  .hasKind(SpanKind.SERVER)
                  .hasAttributesSatisfying(
                      equalTo(ERROR_TYPE, UnsupportedOperationException.class.getName()),
                      equalTo(HTTP_RESPONSE_STATUS_CODE, null))));
    } finally {
      server.stop();
    }
  }
}
