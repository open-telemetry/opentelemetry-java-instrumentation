/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jaxrs.v3_0.cxf.v4_0;

import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;

import io.opentelemetry.instrumentation.api.internal.HttpConstants;
import io.opentelemetry.instrumentation.jaxrs.v3_0.JaxRsHttpServerTest;
import io.opentelemetry.instrumentation.jaxrs.v3_0.test.JaxRsTestApplication;
import io.opentelemetry.instrumentation.jaxrs.v3_0.test.JaxRsTestExceptionMapper;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerTestOptions;
import java.util.ArrayList;
import org.apache.cxf.endpoint.Server;
import org.apache.cxf.jaxrs.JAXRSServerFactoryBean;
import org.junit.jupiter.api.extension.RegisterExtension;

class CxfHttpServerTest extends JaxRsHttpServerTest<Server> {
  private static final boolean EXPERIMENTAL_ATTRIBUTES =
      Boolean.getBoolean("otel.instrumentation.jaxrs.experimental-span-attributes");

  @RegisterExtension
  static final InstrumentationExtension testing = HttpServerInstrumentationExtension.forAgent();

  @Override
  protected Server setupServer() {
    JAXRSServerFactoryBean serverFactory = new JAXRSServerFactoryBean();
    JaxRsTestApplication application = new JaxRsTestApplication();
    serverFactory.setApplication(application);
    serverFactory.setResourceClasses(new ArrayList<>(application.getClasses()));
    serverFactory.setProvider(new JaxRsTestExceptionMapper());
    serverFactory.setAddress(buildAddress().toString());
    return serverFactory.create();
  }

  @Override
  protected void stopServer(Server server) {
    server.destroy();
  }

  @Override
  protected void configure(HttpServerTestOptions options) {
    super.configure(options);
    options.setResponseCodeOnNonStandardHttpMethod(500);
    options.setExpectedHttpRoute((endpoint, method) ->
        testLatestDeps() && HttpConstants._OTHER.equals(method)
            ? "/*"
            : expectedHttpRoute(endpoint, method));
  }

  @Override
  protected boolean testExperimental() {
    return EXPERIMENTAL_ATTRIBUTES;
  }
}
