/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.jetty12;

import io.opentelemetry.instrumentation.servlet.v5_0.AbstractJettySnippetAppendTest;
import jakarta.servlet.http.HttpServlet;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.ee10.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.junit.jupiter.api.Test;

class Jetty12Ee10SnippetAppendTest extends AbstractJettySnippetAppendTest {
  private Server server;

  @Override
  protected int startServer(HttpServlet servlet) throws Exception {
    server = new Server(0);
    ServletContextHandler context = new ServletContextHandler("/");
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
  void prefixedAddHeaderRedeclaresContentLength() {
    assertIncludeLengthRedeclaration("addHeader", true);
  }

  @Test
  void ignoredIncludeResetDoesNotDiscardPartialTag() {
    assertIgnoredIncludeReset();
  }
}
