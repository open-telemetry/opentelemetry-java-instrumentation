/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.servlet.v5_0;

import static io.opentelemetry.instrumentation.servlet.v5_0.AbstractServlet5Test.HTML_PRINT_WRITER;
import static io.opentelemetry.instrumentation.servlet.v5_0.AbstractServlet5Test.HTML_SERVLET_OUTPUT_STREAM;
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
import jakarta.servlet.AsyncContext;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.concurrent.CountDownLatch;

public class TestServlet5 {
  public static final String SNIPPET_REPLACEMENT_TEXT =
      "Replacement body without a head tag, but with its own Content-Length.";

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
                setSnippetContentLength(req, resp, body.length(), true);
                resp.setContentType("text/html");
                writer.write("<he");
                writer.write("ad>late content type</head>");
              } else {
                resp.setContentType("text/html");
                setSnippetContentLength(req, resp, endpoint.getBody().length(), true);
                resp.getWriter().print(endpoint.getBody());
              }
            } else if (HTML_SERVLET_OUTPUT_STREAM.equals(endpoint)) {
              resp.setStatus(endpoint.getStatus());
              if ("true".equals(req.getParameter("lateContentType"))) {
                String body = "<head>late content type</head>";
                ServletOutputStream output = resp.getOutputStream();
                setSnippetContentLength(req, resp, body.length(), true);
                resp.setContentType("text/html");
                output.write("<he".getBytes(UTF_8));
                output.write("ad>late content type</head>".getBytes(UTF_8));
              } else {
                resp.setContentType("text/html");
                setSnippetContentLength(req, resp, endpoint.getBody().length(), true);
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
                  setSnippetContentLength(req, resp, endpoint.getBody().length(), true);
                  resp.getWriter().print(endpoint.getBody());
                  context.complete();
                } else if (HTML_SERVLET_OUTPUT_STREAM.equals(endpoint)) {
                  resp.setContentType("text/html");
                  resp.setStatus(endpoint.getStatus());
                  setSnippetContentLength(req, resp, endpoint.getBody().length(), false);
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
                // intentionally testing setting status before contentType here to cover that case
                // somewhere
                resp.setStatus(endpoint.getStatus());
                resp.setContentType("text/html");
                setSnippetContentLength(req, resp, endpoint.getBody().length(), false);
                resp.getWriter().print(endpoint.getBody());
              } else if (HTML_SERVLET_OUTPUT_STREAM.equals(endpoint)) {
                resp.setContentType("text/html");
                resp.setStatus(endpoint.getStatus());
                setSnippetContentLength(req, resp, endpoint.getBody().length(), false);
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

  private TestServlet5() {}

  private static void setSnippetContentLength(
      HttpServletRequest request,
      HttpServletResponse response,
      int length,
      boolean defaultDeclared) {
    String mode = request.getParameter("snippetContentLength");
    if ("declared".equals(mode) || (defaultDeclared && !"absent".equals(mode))) {
      response.setContentLength(length);
      if ("declared".equals(mode)) {
        response.setHeader(
            "X-Test-Declared-Length",
            Boolean.toString(
                response.containsHeader("Content-Length")
                    || response.getHeader("Content-Length") != null));
      }
    }
  }

  @WebServlet
  public static class SnippetReplacement extends HttpServlet {
    private static final String CACHED_WRITER = SnippetReplacement.class.getName() + ".writer";
    private static final String CACHED_STREAM = SnippetReplacement.class.getName() + ".stream";

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response)
        throws ServletException, IOException {
      String operation = request.getParameter("operation");
      String body = HTML_SERVLET_OUTPUT_STREAM.getBody();
      boolean declaredLength = Boolean.parseBoolean(request.getParameter("declaredLength"));
      response.setContentType("text/html");
      if ("targetStream".equals(operation)) {
        response.getOutputStream().write(body.getBytes(UTF_8));
        return;
      }
      if ("targetWriter".equals(operation)) {
        response.getWriter().write(body);
        return;
      }
      if ("ambiguousIncludeReset".equals(operation)) {
        ServletOutputStream output = response.getOutputStream();
        output.write("<he".getBytes(UTF_8));
        response.setContentType(null);
        boolean contentTypeCleared = response.getContentType() == null;
        request.getRequestDispatcher("/snippetIncludeReset").include(request, response);
        response.setHeader("X-Test-Content-Type-Cleared", Boolean.toString(contentTypeCleared));
        response.setContentType("text/html");
        response.getOutputStream().write("ad>".getBytes(UTF_8));
        return;
      }
      if ("partialResetBuffer".equals(operation)) {
        if (declaredLength) {
          response.setContentLength(body.length() + 3);
          recordLengthVisibility(response);
        }
        ServletOutputStream output = response.getOutputStream();
        output.write("<he".getBytes(UTF_8));
        response.resetBuffer();
        output.write(("ad>" + body).getBytes(UTF_8));
        return;
      }
      if (declaredLength) {
        int length =
            "sameLength".equals(operation) ? SNIPPET_REPLACEMENT_TEXT.length() : body.length();
        response.setContentLength(length);
        recordLengthVisibility(response);
      }
      if ("cachedWriterForward".equals(operation)) {
        Object cachedWriter = request.getAttribute(CACHED_WRITER);
        if (cachedWriter == null) {
          PrintWriter writer = response.getWriter();
          writer.write("<head>discard me");
          request.setAttribute(CACHED_WRITER, writer);
          request
              .getRequestDispatcher("/snippetReplacement?operation=cachedWriterForward")
              .forward(request, response);
        } else {
          ((PrintWriter) cachedWriter).write(body);
        }
        return;
      }
      if ("cachedStreamForward".equals(operation)) {
        ServletOutputStream cachedStream =
            (ServletOutputStream) request.getAttribute(CACHED_STREAM);
        if (cachedStream == null) {
          cachedStream = response.getOutputStream();
          cachedStream.write("<head>discard me</head>".getBytes(UTF_8));
          request.setAttribute(CACHED_STREAM, cachedStream);
          request
              .getRequestDispatcher("/snippetReplacement?operation=cachedStreamForward")
              .forward(request, response);
        } else {
          cachedStream.write(body.getBytes(UTF_8));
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
      if ("writerToStreamForward".equals(operation)) {
        response.getWriter().write("<head>discard me");
        request
            .getRequestDispatcher("/snippetReplacement?operation=targetStream")
            .forward(request, response);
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
        case "includeReset":
          request.getRequestDispatcher("/snippetIncludeReset").include(request, response);
          response.setHeader(
              "X-Test-Reset-Observed", Boolean.toString(response.getContentType() == null));
          response.setContentType("text/html");
          output = response.getOutputStream();
          break;
        case "includeResetBuffer":
          request
              .getRequestDispatcher("/snippetIncludeReset?buffer=true")
              .include(request, response);
          break;
        case "reset":
          response.reset();
          response.setContentType("text/html");
          if (declaredLength) {
            response.setContentLength(body.length());
            recordLengthVisibility(response);
          }
          output = response.getOutputStream();
          break;
        case "forward":
          request
              .getRequestDispatcher("/snippetReplacement?operation=targetStream")
              .forward(request, response);
          return;
        case "streamToWriterForward":
          request
              .getRequestDispatcher("/snippetReplacement?operation=targetWriter")
              .forward(request, response);
          return;
        case "rejectedForward":
          response.flushBuffer();
          try {
            request
                .getRequestDispatcher("/snippetReplacement?operation=targetStream")
                .forward(request, response);
          } catch (IllegalStateException ignored) {
            break;
          }
          throw new ServletException("Forward unexpectedly succeeded");
        default:
          throw new ServletException("Unknown operation: " + operation);
      }
      output.write(body.getBytes(UTF_8));
    }

    private static void recordLengthVisibility(HttpServletResponse response) {
      response.setHeader(
          "X-Test-Length-Present", Boolean.toString(response.containsHeader("Content-Length")));
      response.setHeader(
          "X-Test-Length-Readable", Boolean.toString(response.getHeader("Content-Length") != null));
    }
  }

  @WebServlet
  public static class SnippetIncludeReset extends HttpServlet {
    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) {
      if (Boolean.parseBoolean(request.getParameter("buffer"))) {
        response.resetBuffer();
      } else {
        response.reset();
      }
    }
  }
}
