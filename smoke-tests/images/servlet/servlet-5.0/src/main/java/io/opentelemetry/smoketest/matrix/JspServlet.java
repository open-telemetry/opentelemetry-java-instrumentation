/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.smoketest.matrix;

import static java.nio.charset.StandardCharsets.UTF_8;

import jakarta.servlet.AsyncContext;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

public class JspServlet extends HttpServlet {
  private static final long serialVersionUID = 1L;

  @Override
  protected void doGet(HttpServletRequest req, HttpServletResponse resp)
      throws IOException, ServletException {
    if ("/snippet-error-page".equals(req.getServletPath())) {
      String body = "<html><head></head><body>Error page</body></html>";
      resp.setStatus(500);
      resp.setHeader("X-Snippet-Dispatcher", req.getDispatcherType().name());
      resp.setContentType("text/html;charset=UTF-8");
      resp.setContentLength(body.length());
      resp.getWriter().write(body);
      return;
    }
    String scenario = req.getParameter("snippetScenario");
    if ("same-length-reset".equals(scenario)) {
      String body = "Replacement body without a head tag, but with its own Content-Length.";
      resp.setContentType("text/html");
      resp.setContentLength(body.length() - Integer.parseInt(req.getParameter("snippetLength")));
      resp.getWriter().write("<head>discard me");
      AsyncContext async = req.startAsync();
      try {
        HttpServletResponse rawResponse = (HttpServletResponse) async.getResponse();
        rawResponse.setContentLength(body.length());
        rawResponse.resetBuffer();
        resp.getWriter().write(body);
      } finally {
        async.complete();
      }
      return;
    }
    if ("async-reset".equals(scenario)) {
      resp.setContentType("text/html");
      resp.getWriter().write("<head>discard me");
      AsyncContext async = req.startAsync();
      async.getResponse().resetBuffer();
      async.dispatch("/test.jsp");
      return;
    }
    if ("forward".equals(scenario) || "error".equals(scenario)) {
      resp.setContentType("text/html");
      if ("error".equals(scenario)) {
        resp.setContentLength(1000);
      }
      resp.getOutputStream().write("<head>discard me".getBytes(UTF_8));
      if ("error".equals(scenario)) {
        throw new SnippetError();
      }
    }
    RequestDispatcher resultView = req.getRequestDispatcher("test.jsp");
    resultView.forward(req, resp);
  }

  public static class SnippetError extends ServletException {
    private static final long serialVersionUID = 1L;
  }
}
