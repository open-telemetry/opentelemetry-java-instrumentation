/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.restlet.v2_5.spring;

import io.opentelemetry.instrumentation.restlet.v2_5.AbstractRestletServerTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerTestOptions;
import org.restlet.Component;
import org.restlet.Server;
import org.restlet.routing.Router;
import org.springframework.context.support.ClassPathXmlApplicationContext;

public abstract class AbstractSpringServerTest extends AbstractRestletServerTest {

  protected Router router;
  private ClassPathXmlApplicationContext context;

  protected abstract String getConfigurationName();

  @Override
  protected void setupServer(Component component) {
    context = new ClassPathXmlApplicationContext(getConfigurationName());
    router = (Router) context.getBean("testRouter");
    Server server = (Server) context.getBean("testServer", "http", port);
    component.getServers().add(server);
  }

  @Override
  protected void stopServer(Component component) throws Exception {
    try {
      super.stopServer(component);
    } finally {
      context.close();
    }
  }

  @Override
  protected void setupRouting() {
    attach(router);
  }

  @Override
  protected String expectedNotFoundRoute() {
    return null;
  }

  @Override
  protected void configure(HttpServerTestOptions options) {
    super.configure(options);
    options.setResponseCodeOnNonStandardHttpMethod(405);
  }
}
