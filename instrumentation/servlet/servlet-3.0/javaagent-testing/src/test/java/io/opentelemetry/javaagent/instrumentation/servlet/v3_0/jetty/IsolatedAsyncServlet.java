/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0.jetty;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import javax.servlet.DispatcherType;
import javax.servlet.ServletException;
import javax.servlet.ServletOutputStream;
import javax.servlet.ServletRequest;
import javax.servlet.ServletResponse;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

public class IsolatedAsyncServlet extends HttpServlet {
  private static final long serialVersionUID = 1L;
  private static final String STREAM = "test.saved-stream";
  private static final byte[] BODY =
      "<html><head><title>Async</title></head><body>done</body></html>".getBytes(UTF_8);

  @Override
  @SuppressWarnings("RedundantOverride") // The agent must instrument this child-loaded method.
  public void service(ServletRequest request, ServletResponse response)
      throws ServletException, IOException {
    super.service(request, response);
  }

  @Override
  protected void doGet(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    if (request.getDispatcherType() == DispatcherType.REQUEST) {
      response.setContentType("text/html;charset=UTF-8");
      request.setAttribute(STREAM, response.getOutputStream());
      request.startAsync().dispatch("/async/saved");
      return;
    }

    ServletOutputStream output;
    if ("/reacquire".equals(request.getPathInfo())) {
      Class<?> initial = (Class<?>) request.getAttribute("test.initial-wrapper");
      Class<?> current = response.getClass();
      if (!initial
              .getName()
              .equals(
                  "io.opentelemetry.javaagent.instrumentation.servlet.v3_0.snippet.Servlet3SnippetInjectingResponseWrapper")
          || !initial.getName().equals(current.getName())
          || initial.getClassLoader() == current.getClassLoader()) {
        throw new IllegalStateException(
            "Expected wrappers from distinct loaders: " + initial + ", " + current);
      }
      output = response.getOutputStream();
    } else {
      output = (ServletOutputStream) request.getAttribute(STREAM);
    }
    output.write(BODY);
  }
}
