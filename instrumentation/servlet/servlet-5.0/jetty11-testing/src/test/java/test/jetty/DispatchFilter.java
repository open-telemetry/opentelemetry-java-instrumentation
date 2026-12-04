/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package test.jetty;

import static java.nio.charset.StandardCharsets.UTF_8;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;

public class DispatchFilter implements Filter {
  @Override
  public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    request.setAttribute("initialWrapper", response.getClass());
    request.setAttribute("filterClass", getClass());
    response.setContentType("text/html;charset=UTF-8");
    response.setContentLength(
        "<html><head><title>Async</title></head><body>done</body></html>".getBytes(UTF_8).length);
    request.setAttribute("savedStream", response.getOutputStream());
    String uri = ((HttpServletRequest) request).getRequestURI();
    String path = uri.substring(uri.lastIndexOf('/'));
    request.startAsync().dispatch("/async" + path);
  }
}
