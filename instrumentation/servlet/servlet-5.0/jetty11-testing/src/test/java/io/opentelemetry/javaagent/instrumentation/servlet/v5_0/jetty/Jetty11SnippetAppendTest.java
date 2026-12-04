/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.jetty;

import io.opentelemetry.instrumentation.servlet.v5_0.AbstractJettySnippetAppendTest;
import jakarta.servlet.http.HttpServlet;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.servlet.ServletContextHandler;
import org.eclipse.jetty.servlet.ServletHolder;
import org.junit.jupiter.api.Test;

class Jetty11SnippetAppendTest extends AbstractJettySnippetAppendTest {
  private Server server;

  @Override
  protected int startServer(HttpServlet servlet) throws Exception {
    server = new Server(0);
    ServletContextHandler context = new ServletContextHandler();
    context.setContextPath("/");
    ServletHolder holder = new ServletHolder(servlet);
    holder.setAsyncSupported(true);
    context.addServlet(holder, "/");
    server.setHandler(context);
    server.start();
    return ((ServerConnector) server.getConnectors()[0]).getLocalPort();
  }

  @Override
  protected void stopServer() throws Exception {
    server.stop();
    server.destroy();
  }

  @Test
  void prefixedAddHeaderDoesNotRedeclareContentLength() {
    assertIncludeLengthRedeclaration("addHeader", false);
  }
}
