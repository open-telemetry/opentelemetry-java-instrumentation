/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.undertow;

import io.opentelemetry.instrumentation.servlet.v5_0.AbstractServlet5Test;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerTestOptions;
import io.undertow.Handlers;
import io.undertow.Undertow;
import io.undertow.servlet.Servlets;
import io.undertow.servlet.api.DeploymentInfo;
import io.undertow.servlet.api.DeploymentManager;
import jakarta.servlet.Servlet;
import org.junit.jupiter.api.extension.RegisterExtension;

abstract class UndertowServlet5Test extends AbstractServlet5Test<Undertow, DeploymentInfo> {

  @RegisterExtension
  protected static final InstrumentationExtension testing =
      HttpServerInstrumentationExtension.forAgent();

  @Override
  protected void configure(HttpServerTestOptions options) {
    super.configure(options);
    options.setTestNotFound(false);
    options.setContextPath("/undertow-context");
  }

  @Override
  protected Undertow setupServer() throws Exception {
    DeploymentInfo deployment =
        Servlets.deployment()
            .setClassLoader(UndertowServlet5Test.class.getClassLoader())
            .setContextPath(getContextPath())
            .setDeploymentName("undertow-test.war");
    setupServlets(deployment);

    DeploymentManager manager = Servlets.defaultContainer().addDeployment(deployment);
    manager.deploy();

    Undertow server =
        Undertow.builder()
            .addHttpListener(port, "localhost")
            .setHandler(Handlers.path().addPrefixPath(getContextPath(), manager.start()))
            .build();
    server.start();
    return server;
  }

  @Override
  public void stopServer(Undertow server) {
    server.stop();
  }

  @Override
  public void addServlet(DeploymentInfo deployment, String path, Class<? extends Servlet> servlet) {
    deployment.addServlet(Servlets.servlet(path, servlet).addMapping(path).setAsyncSupported(true));
  }
}
