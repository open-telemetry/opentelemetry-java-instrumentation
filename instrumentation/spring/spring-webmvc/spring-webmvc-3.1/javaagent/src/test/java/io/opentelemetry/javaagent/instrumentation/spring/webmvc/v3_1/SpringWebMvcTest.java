/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.webmvc.v3_1;

import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeName;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.semconv.CodeAttributes.CODE_FUNCTION_NAME;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.testing.internal.armeria.client.WebClient;
import io.opentelemetry.testing.internal.armeria.common.AggregatedHttpResponse;
import io.opentelemetry.testing.internal.armeria.common.HttpStatus;
import java.nio.file.Path;
import org.apache.catalina.Context;
import org.apache.catalina.Wrapper;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.startup.Tomcat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.DispatcherServlet;

class SpringWebMvcTest {
  @RegisterExtension
  private static final InstrumentationExtension testing =
      AgentInstrumentationExtension.builder()
          .allowAdditionalSpanScopes("io.opentelemetry.tomcat-7.0")
          .build();

  @RegisterExtension private final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  @Test
  void namesServerSpanAndTracesController(@TempDir Path baseDir) throws Exception {
    Tomcat tomcat = new Tomcat();
    cleanup.deferCleanup(tomcat::destroy);
    tomcat.setBaseDir(baseDir.toString());
    tomcat.setPort(0);
    Connector connector = tomcat.getConnector();
    connector.setProperty("address", "127.0.0.1");
    Context context = tomcat.addContext("", baseDir.toString());
    Wrapper servlet = Tomcat.addServlet(context, "mvc", new DispatcherServlet());
    servlet.addInitParameter("contextConfigLocation", "classpath:mvc-servlet.xml");
    servlet.setLoadOnStartup(1);
    context.addServletMapping("/", "mvc");
    tomcat.start();
    cleanup.deferCleanup(tomcat::stop);

    AggregatedHttpResponse response =
        WebClient.of("h1c://127.0.0.1:" + connector.getLocalPort())
            .get("/items/42")
            .aggregate()
            .join();
    assertThat(response.status()).isEqualTo(HttpStatus.OK);
    assertThat(response.contentUtf8()).isEqualTo("42");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("GET /items/{id}")
                    .hasKind(SpanKind.SERVER)
                    .hasNoParent()
                    .hasAttribute(equalTo(HTTP_ROUTE, "/items/{id}")),
            span ->
                span.hasName("ItemController.item")
                    .hasKind(SpanKind.INTERNAL)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(CODE_FUNCTION_NAME, ItemController.class.getName() + ".item"))
                    .satisfies(hasScopeName("io.opentelemetry.spring-webmvc-3.1"))));
  }

  @Controller
  public static class ItemController {
    @RequestMapping(value = "/items/{id}", method = RequestMethod.GET)
    @ResponseBody
    public String item(@PathVariable("id") String id) {
      return id;
    }
  }
}
