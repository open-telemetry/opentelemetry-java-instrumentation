/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.jetty.fixture;

import static java.nio.charset.StandardCharsets.UTF_8;

import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

public class AsyncSnippetServlet extends HttpServlet {
  private static final long serialVersionUID = 1L;
  private static final byte[] BODY =
      "<html><head><title>Async</title></head><body>done</body></html>".getBytes(UTF_8);

  @Override
  @SuppressWarnings("RedundantOverride") // Install servlet advice in the webapp class loader.
  public void service(ServletRequest request, ServletResponse response)
      throws ServletException, IOException {
    super.service(request, response);
  }

  @Override
  protected void doGet(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    Class<?> initialWrapper = (Class<?>) request.getAttribute("initialWrapper");
    Class<?> dispatchWrapper = response.getClass();
    response.setHeader("X-Wrapper-Name", dispatchWrapper.getName());
    response.setHeader(
        "X-Different-Application-Loaders",
        Boolean.toString(
            ((Class<?>) request.getAttribute("filterClass")).getClassLoader()
                != getClass().getClassLoader()));
    response.setHeader(
        "X-Same-Wrapper-Name",
        Boolean.toString(initialWrapper.getName().equals(dispatchWrapper.getName())));
    response.setHeader(
        "X-Different-Wrapper-Loaders",
        Boolean.toString(initialWrapper.getClassLoader() != dispatchWrapper.getClassLoader()));
    ServletOutputStream saved = (ServletOutputStream) request.getAttribute("savedStream");
    ServletOutputStream stream =
        request.getRequestURI().endsWith("/reacquire") ? response.getOutputStream() : saved;
    if (request.getRequestURI().endsWith("/reacquire")) {
      response.setHeader("X-Same-Stream", Boolean.toString(saved == stream));
    }
    response.setContentType("text/html;charset=UTF-8");
    response.setContentLength(BODY.length);
    stream.write(BODY);
  }
}
