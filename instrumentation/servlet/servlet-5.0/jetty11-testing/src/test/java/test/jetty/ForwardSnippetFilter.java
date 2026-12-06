/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package test.jetty;

import static java.nio.charset.StandardCharsets.UTF_8;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

public class ForwardSnippetFilter implements Filter {
  @Override
  public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
      throws IOException {
    Class<?> dispatcherClass = (Class<?>) request.getAttribute("dispatcherClass");
    ((HttpServletResponse) response)
        .setHeader(
            "X-Different-Dispatcher-Loader",
            Boolean.toString(dispatcherClass.getClassLoader() != getClass().getClassLoader()));
    response
        .getOutputStream()
        .write("<html><head></head><body>Forwarded</body></html>".getBytes(UTF_8));
  }
}
