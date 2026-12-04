/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.servlet.v3_0;

import static io.opentelemetry.instrumentation.servlet.v3_0.AbstractServlet3Test.HTML_PRINT_WRITER;
import static io.opentelemetry.instrumentation.servlet.v3_0.AbstractServlet3Test.HTML_SERVLET_OUTPUT_STREAM;
import static io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerTest.controller;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.CAPTURE_HEADERS;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.CAPTURE_PARAMETERS;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.ERROR;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.EXCEPTION;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.INDEXED_CHILD;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.QUERY_PARAM;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.REDIRECT;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.SUCCESS;
import static java.nio.charset.StandardCharsets.UTF_8;

import io.opentelemetry.instrumentation.testing.GlobalTraceUtil;
import io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.concurrent.CountDownLatch;
import javax.servlet.AsyncContext;
import javax.servlet.RequestDispatcher;
import javax.servlet.ServletException;
import javax.servlet.ServletOutputStream;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpServletResponseWrapper;

public class TestServlet3 {
  public static final String SNIPPET_REPLACEMENT_TEXT =
      "Replacement body without a head tag, but with its own Content-Length.";
  private static final String INCLUDE_SUFFIX = "ad><title>included</title></head>";
  private static final String RAW_RESPONSE = TestServlet3.class.getName() + ".rawResponse";

  private TestServlet3() {}

  @WebServlet(asyncSupported = true)
  public static class SnippetAsyncIncludeSplitHead extends HttpServlet {
    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
        throws ServletException, IOException {
      response.setContentType("text/html");
      String setter = request.getParameter("setter");
      String operation = request.getParameter("operation");
      boolean resetBuffer = "rawReset".equals(operation) || "delegatedReset".equals(operation);
      if (setter != null) {
        int length = resetBuffer ? SNIPPET_REPLACEMENT_TEXT.length() : INCLUDE_SUFFIX.length() + 3;
        switch (setter) {
          case "setHeader":
            response.setHeader("Content-Length", Integer.toString(length));
            break;
          case "addHeader":
            response.addHeader("Content-Length", Integer.toString(length));
            break;
          case "setIntHeader":
            response.setIntHeader("Content-Length", length);
            break;
          case "addIntHeader":
            response.addIntHeader("Content-Length", length);
            break;
          default:
            response.setContentLength(length);
        }
      }
      if ("stream".equals(operation)) {
        response.getOutputStream().write("<he".getBytes(UTF_8));
      } else {
        response.getWriter().write(resetBuffer ? "<head>discard me" : "<he");
      }
      RequestDispatcher dispatcher = request.getRequestDispatcher("/snippetIncludeSplitHead");
      if ("regular".equals(request.getParameter("mode"))) {
        dispatcher.include(request, response);
        return;
      }
      AsyncContext async = request.startAsync();
      HttpServletResponse raw = (HttpServletResponse) async.getResponse();
      request.setAttribute(RAW_RESPONSE, raw);
      if ("applicationWrapper".equals(request.getParameter("mode"))) {
        dispatcher.include(
            request,
            new HttpServletResponseWrapper(raw) {
              @Override
              public void setContentLength(int length) {}
            });
      } else {
        dispatcher.include(request, raw);
      }
      async.complete();
    }
  }

  @WebServlet
  public static class SnippetIncludeSplitHead extends HttpServlet {
    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
        throws IOException {
      if (request.getParameter("setter") != null) {
        response.setHeader("Content-Length", "1");
      }
      String operation = request.getParameter("operation");
      if ("stream".equals(operation)) {
        ServletOutputStream output = response.getOutputStream();
        output.write(INCLUDE_SUFFIX.getBytes(UTF_8));
        output.flush();
        return;
      }
      String suffix = INCLUDE_SUFFIX;
      if ("ignoredReset".equals(operation)) {
        response.reset();
      } else if ("rawReset".equals(operation)) {
        ((HttpServletResponse) request.getAttribute(RAW_RESPONSE)).resetBuffer();
        suffix = SNIPPET_REPLACEMENT_TEXT;
      } else if ("delegatedReset".equals(operation)) {
        response.resetBuffer();
        suffix = SNIPPET_REPLACEMENT_TEXT;
      }
      PrintWriter writer = response.getWriter();
      writer.write(suffix);
      writer.flush();
    }
  }

  @WebServlet
  public static class SnippetReplacement extends HttpServlet {
    private static final String CACHED_WRITER = SnippetReplacement.class.getName() + ".writer";

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
        throws ServletException, IOException {
      String operation = request.getParameter("operation");
      String body = HTML_SERVLET_OUTPUT_STREAM.getBody();
      response.setContentType("text/html");
      if ("partialResetBuffer".equals(operation)) {
        response.setContentLength(body.length() + 3);
        ServletOutputStream output = response.getOutputStream();
        output.write("<he".getBytes(UTF_8));
        response.resetBuffer();
        output.write(("ad>" + body).getBytes(UTF_8));
        return;
      }
      if (!"rejectedForward".equals(operation) && !"ignoredIncludeReset".equals(operation)) {
        int length =
            "sameLength".equals(operation)
                ? SNIPPET_REPLACEMENT_TEXT.length()
                    - Integer.parseInt(request.getParameter("snippetLength"))
                : body.length();
        response.setContentLength(length);
      }
      if ("cachedWriterForward".equals(operation)) {
        Object cachedWriter = request.getAttribute(CACHED_WRITER);
        if (cachedWriter == null) {
          PrintWriter writer = response.getWriter();
          writer.write("<head>discard me");
          request.setAttribute(CACHED_WRITER, writer);
          request
              .getRequestDispatcher(request.getServletPath() + "?operation=cachedWriterForward")
              .forward(request, response);
        } else {
          response.getOutputStream();
          ((PrintWriter) cachedWriter).write(body);
        }
        return;
      }
      if ("writerResetBuffer".equals(operation)) {
        PrintWriter writer = response.getWriter();
        writer.write("<head>discard me");
        response.resetBuffer();
        writer.write(body);
        return;
      }
      ServletOutputStream output = response.getOutputStream();
      output.write("<head>discard me".getBytes(UTF_8));
      switch (operation) {
        case "resetBuffer":
          response.resetBuffer();
          break;
        case "sameLength":
          response.setContentLength(SNIPPET_REPLACEMENT_TEXT.length());
          response.resetBuffer();
          output.write(SNIPPET_REPLACEMENT_TEXT.getBytes(UTF_8));
          return;
        case "ignoredIncludeReset":
          request.getRequestDispatcher("/snippetIncludeReset").include(request, response);
          break;
        case "reset":
          response.reset();
          response.setContentType("text/html");
          response.setContentLength(body.length());
          output = response.getOutputStream();
          break;
        case "forward":
          request
              .getRequestDispatcher(HTML_SERVLET_OUTPUT_STREAM.getPath())
              .forward(request, response);
          return;
        case "rejectedForward":
          response.flushBuffer();
          try {
            request
                .getRequestDispatcher(HTML_SERVLET_OUTPUT_STREAM.getPath())
                .forward(request, response);
          } catch (IllegalStateException expected) {
            break;
          }
          throw new ServletException("Forward unexpectedly succeeded");
        default:
          throw new ServletException("Unknown operation: " + operation);
      }
      output.write(body.getBytes(UTF_8));
    }
  }

  @WebServlet
  public static class SnippetIncludeReset extends HttpServlet {
    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) {
      response.reset();
    }
  }

  @WebServlet
  public static class Sync extends HttpServlet {
    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) throws IOException {
      String servletPath = (String) req.getAttribute(RequestDispatcher.INCLUDE_SERVLET_PATH);
      if (servletPath == null) {
        servletPath = req.getServletPath();
      }

      ServerEndpoint endpoint = ServerEndpoint.forPath(servletPath);
      controller(
          endpoint,
          () -> {
            resp.setContentType("text/plain");
            if (SUCCESS.equals(endpoint)) {
              resp.setStatus(endpoint.getStatus());
              resp.getWriter().print(endpoint.getBody());
            } else if (INDEXED_CHILD.equals(endpoint)) {
              endpoint.collectSpanAttributes(req::getParameter);
              resp.setStatus(endpoint.getStatus());
              resp.getWriter().print(endpoint.getBody());
            } else if (QUERY_PARAM.equals(endpoint)) {
              resp.setStatus(endpoint.getStatus());
              resp.getWriter().print(req.getQueryString());
            } else if (REDIRECT.equals(endpoint)) {
              resp.sendRedirect(endpoint.getBody());
            } else if (CAPTURE_HEADERS.equals(endpoint)) {
              resp.setHeader("X-Test-Response", req.getHeader("X-Test-Request"));
              resp.setStatus(endpoint.getStatus());
              resp.getWriter().print(endpoint.getBody());
            } else if (CAPTURE_PARAMETERS.equals(endpoint)) {
              req.setCharacterEncoding("UTF8");
              String value = req.getParameter("test-parameter");
              if (!"test value õäöü".equals(value)) {
                throw new IllegalStateException(
                    "request parameter does not have expected value " + value);
              }

              resp.setStatus(endpoint.getStatus());
              resp.getWriter().print(endpoint.getBody());
            } else if (ERROR.equals(endpoint)) {
              resp.sendError(endpoint.getStatus(), endpoint.getBody());
            } else if (EXCEPTION.equals(endpoint)) {
              throw new IllegalStateException(endpoint.getBody());
            } else if (HTML_PRINT_WRITER.equals(endpoint)) {
              resp.setStatus(endpoint.getStatus());
              if ("true".equals(req.getParameter("lateContentType"))) {
                String body = "<head>late content type</head>";
                PrintWriter writer = resp.getWriter();
                resp.setContentLength(body.length());
                resp.setContentType("text/html");
                writer.write("<he");
                writer.write("ad>late content type</head>");
              } else {
                resp.setContentType("text/html");
                resp.setContentLength(endpoint.getBody().length());
                resp.getWriter().print(endpoint.getBody());
              }
            } else if (HTML_SERVLET_OUTPUT_STREAM.equals(endpoint)) {
              resp.setStatus(endpoint.getStatus());
              if ("true".equals(req.getParameter("lateContentType"))) {
                String body = "<head>late content type</head>";
                ServletOutputStream output = resp.getOutputStream();
                resp.setContentLength(body.length());
                resp.setContentType("text/html");
                output.write("<he".getBytes(UTF_8));
                output.write("ad>late content type</head>".getBytes(UTF_8));
              } else {
                resp.setContentType("text/html");
                resp.setContentLength(endpoint.getBody().length());
                byte[] body = endpoint.getBody().getBytes(UTF_8);
                resp.getOutputStream().write(body, 0, body.length);
              }
            }
            return null;
          });
    }
  }

  @WebServlet(asyncSupported = true)
  public static class Async extends HttpServlet {
    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) {
      ServerEndpoint endpoint = ServerEndpoint.forPath(req.getServletPath());
      CountDownLatch latch = new CountDownLatch(1);
      boolean startAsyncInSpan =
          SUCCESS.equals(endpoint) && "true".equals(req.getParameter("startAsyncInSpan"));
      AsyncContext context =
          startAsyncInSpan
              ? GlobalTraceUtil.runWithSpan("startAsync", () -> req.startAsync())
              : req.startAsync();
      if (endpoint.equals(EXCEPTION)) {
        context.setTimeout(5000);
      }

      context.start(() -> {
        try {
          controller(
              endpoint,
              () -> {
                resp.setContentType("text/plain");
                if (SUCCESS.equals(endpoint)) {
                  resp.setStatus(endpoint.getStatus());
                  resp.getWriter().print(endpoint.getBody());
                  context.complete();
                } else if (INDEXED_CHILD.equals(endpoint)) {
                  endpoint.collectSpanAttributes(req::getParameter);
                  resp.setStatus(endpoint.getStatus());
                  resp.getWriter().print(endpoint.getBody());
                  context.complete();
                } else if (QUERY_PARAM.equals(endpoint)) {
                  resp.setStatus(endpoint.getStatus());
                  resp.getWriter().print(req.getQueryString());
                  context.complete();
                } else if (REDIRECT.equals(endpoint)) {
                  resp.sendRedirect(endpoint.getBody());
                  context.complete();
                } else if (CAPTURE_HEADERS.equals(endpoint)) {
                  resp.setHeader("X-Test-Response", req.getHeader("X-Test-Request"));
                  resp.setStatus(endpoint.getStatus());
                  resp.getWriter().print(endpoint.getBody());
                  context.complete();
                } else if (CAPTURE_PARAMETERS.equals(endpoint)) {
                  req.setCharacterEncoding("UTF8");
                  String value = req.getParameter("test-parameter");
                  if (!"test value õäöü".equals(value)) {
                    throw new IllegalStateException(
                        "request parameter does not have expected value " + value);
                  }

                  resp.setStatus(endpoint.getStatus());
                  resp.getWriter().print(endpoint.getBody());
                  context.complete();
                } else if (ERROR.equals(endpoint)) {
                  resp.setStatus(endpoint.getStatus());
                  resp.getWriter().print(endpoint.getBody());
                  context.complete();
                } else if (EXCEPTION.equals(endpoint)) {
                  resp.setStatus(endpoint.getStatus());
                  PrintWriter writer = resp.getWriter();
                  writer.print(endpoint.getBody());
                  if (req.getServletContext().getClass().getName().contains("catalina")) {
                    // on tomcat close the writer to ensure response is sent immediately,
                    // otherwise there is a chance that tomcat resets the connection before the
                    // response is sent
                    writer.close();
                    resp.flushBuffer();
                  }
                  throw new IllegalStateException(endpoint.getBody());
                } else if (HTML_PRINT_WRITER.equals(endpoint)) {
                  resp.setContentType("text/html");
                  resp.setStatus(endpoint.getStatus());
                  resp.setContentLength(endpoint.getBody().length());
                  resp.getWriter().print(endpoint.getBody());
                  context.complete();
                } else if (HTML_SERVLET_OUTPUT_STREAM.equals(endpoint)) {
                  resp.setContentType("text/html");
                  resp.setStatus(endpoint.getStatus());
                  resp.getOutputStream().print(endpoint.getBody());
                  context.complete();
                }
                return null;
              });
        } catch (Exception e) {
          if (e instanceof RuntimeException) {
            throw (RuntimeException) e;
          }
          throw new IllegalStateException(e);
        } finally {
          latch.countDown();
        }
      });
      try {
        latch.await();
      } catch (InterruptedException ignored) {
        Thread.currentThread().interrupt();
      }
    }
  }

  @WebServlet(asyncSupported = true)
  public static class FakeAsync extends HttpServlet {
    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) throws IOException {
      AsyncContext context = req.startAsync();
      try {
        ServerEndpoint endpoint = ServerEndpoint.forPath(req.getServletPath());

        controller(
            endpoint,
            () -> {
              resp.setContentType("text/plain");
              if (SUCCESS.equals(endpoint)) {
                resp.setStatus(endpoint.getStatus());
                resp.getWriter().print(endpoint.getBody());
              } else if (INDEXED_CHILD.equals(endpoint)) {
                endpoint.collectSpanAttributes(req::getParameter);
                resp.setStatus(endpoint.getStatus());
                resp.getWriter().print(endpoint.getBody());
              } else if (QUERY_PARAM.equals(endpoint)) {
                resp.setStatus(endpoint.getStatus());
                resp.getWriter().print(req.getQueryString());
              } else if (REDIRECT.equals(endpoint)) {
                resp.sendRedirect(endpoint.getBody());
              } else if (CAPTURE_HEADERS.equals(endpoint)) {
                resp.setHeader("X-Test-Response", req.getHeader("X-Test-Request"));
                resp.setStatus(endpoint.getStatus());
                resp.getWriter().print(endpoint.getBody());
              } else if (CAPTURE_PARAMETERS.equals(endpoint)) {
                req.setCharacterEncoding("UTF8");
                String value = req.getParameter("test-parameter");
                if (!"test value õäöü".equals(value)) {
                  throw new IllegalStateException(
                      "request parameter does not have expected value " + value);
                }

                resp.setStatus(endpoint.getStatus());
                resp.getWriter().print(endpoint.getBody());
              } else if (ERROR.equals(endpoint)) {
                resp.sendError(endpoint.getStatus(), endpoint.getBody());
              } else if (EXCEPTION.equals(endpoint)) {
                resp.setStatus(endpoint.getStatus());
                resp.getWriter().print(endpoint.getBody());
                throw new IllegalStateException(endpoint.getBody());
              } else if (HTML_PRINT_WRITER.equals(endpoint)) {
                // intentionally testing setting status before contentType here to cover that case
                // somewhere
                resp.setStatus(endpoint.getStatus());
                resp.setContentType("text/html");
                resp.getWriter().print(endpoint.getBody());
              } else if (HTML_SERVLET_OUTPUT_STREAM.equals(endpoint)) {
                resp.setContentType("text/html");
                resp.setStatus(endpoint.getStatus());
                resp.getOutputStream().print(endpoint.getBody());
              }
              return null;
            });
      } finally {
        context.complete();
      }
    }
  }

  @WebServlet(asyncSupported = true)
  public static class DispatchImmediate extends HttpServlet {
    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) {
      String target = req.getServletPath().replace("/dispatch", "");
      if (req.getQueryString() != null) {
        target += "?" + req.getQueryString();
      }

      req.startAsync().dispatch(target);
    }
  }

  @WebServlet(asyncSupported = true)
  public static class DispatchAsync extends HttpServlet {
    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) {
      AsyncContext context = req.startAsync();
      context.start(() -> {
        String target = req.getServletPath().replace("/dispatch", "");
        if (req.getQueryString() != null) {
          target += "?" + req.getQueryString();
        }
        context.dispatch(target);
      });
    }
  }

  @WebServlet(asyncSupported = true)
  public static class DispatchRecursive extends HttpServlet {
    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) throws IOException {
      if (req.getServletPath().equals("/recursive")) {
        resp.getWriter().print("Hello Recursive");
        return;
      }

      int depth = Integer.parseInt(req.getParameter("depth"));
      if (depth > 0) {
        req.startAsync().dispatch("/dispatch/recursive?depth=" + (depth - 1));
      } else {
        req.startAsync().dispatch("/recursive");
      }
    }
  }
}
