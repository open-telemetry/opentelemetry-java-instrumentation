/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.javahttpserver;

import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.CAPTURE_HEADERS;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.ERROR;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.EXCEPTION;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.INDEXED_CHILD;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.INDEXED_CHILD_FROM_REQUEST_BODY;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.NOT_FOUND;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.QUERY_PARAM;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.REDIRECT;
import static io.opentelemetry.instrumentation.testing.junit.http.ServerEndpoint.SUCCESS;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;

import com.sun.net.httpserver.HttpContext;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.testing.SpanScopeExpectation;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpServerTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpServerTestOptions;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.testing.internal.armeria.common.QueryParams;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public abstract class AbstractJavaHttpServerTest extends AbstractHttpServerTest<HttpServer> {

  protected void configureContexts(List<HttpContext> contexts) {}

  static void sendResponse(HttpExchange exchange, int status, String response) throws IOException {
    sendResponse(exchange, status, emptyMap(), response);
  }

  static void sendResponse(HttpExchange exchange, int status, Map<String, String> headers)
      throws IOException {
    sendResponse(exchange, status, headers, "");
  }

  static void sendResponse(
      HttpExchange exchange, int status, Map<String, String> headers, String response)
      throws IOException {

    byte[] bytes = response.getBytes(UTF_8);

    // -1 means no content, 0 means unknown content length
    long contentLength = bytes.length == 0 ? -1 : bytes.length;
    exchange.getResponseHeaders().set("Content-Type", "text/plain");
    headers.forEach(exchange.getResponseHeaders()::set);
    exchange.sendResponseHeaders(status, contentLength);
    if (bytes.length != 0) {
      try (OutputStream os = exchange.getResponseBody()) {
        os.write(bytes);
      }
    }
  }

  private static String getUrlQuery(HttpExchange exchange) {
    return exchange.getRequestURI().getQuery();
  }

  @Override
  protected HttpServer setupServer() throws IOException {
    List<HttpContext> contexts = new ArrayList<>();
    HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);

    server.setExecutor(Executors.newCachedThreadPool());
    HttpContext context =
        server.createContext(
            SUCCESS.getPath(),
            ctx ->
                testing()
                    .runWithSpan(
                        "controller",
                        () -> sendResponse(ctx, SUCCESS.getStatus(), SUCCESS.getBody())));

    contexts.add(context);
    context =
        server.createContext(
            REDIRECT.getPath(),
            ctx ->
                testing()
                    .runWithSpan(
                        "controller",
                        () ->
                            sendResponse(
                                ctx,
                                REDIRECT.getStatus(),
                                singletonMap("Location", REDIRECT.getBody()))));

    contexts.add(context);
    context =
        server.createContext(
            ERROR.getPath(),
            ctx ->
                testing()
                    .runWithSpan(
                        "controller", () -> sendResponse(ctx, ERROR.getStatus(), ERROR.getBody())));

    contexts.add(context);
    context =
        server.createContext(
            QUERY_PARAM.getPath(),
            ctx ->
                testing()
                    .runWithSpan(
                        "controller",
                        () ->
                            sendResponse(
                                ctx,
                                QUERY_PARAM.getStatus(),
                                "some="
                                    + QueryParams.fromQueryString(getUrlQuery(ctx)).get("some"))));
    contexts.add(context);
    context =
        server.createContext(
            INDEXED_CHILD.getPath(),
            ctx ->
                testing()
                    .runWithSpan(
                        "controller",
                        () -> {
                          INDEXED_CHILD.collectSpanAttributes(
                              name -> QueryParams.fromQueryString(getUrlQuery(ctx)).get(name));

                          sendResponse(ctx, INDEXED_CHILD.getStatus(), INDEXED_CHILD.getBody());
                        }));
    contexts.add(context);
    context =
        server.createContext(
            INDEXED_CHILD_FROM_REQUEST_BODY.getPath(),
            ctx ->
                testing()
                    .runWithSpan(
                        "controller",
                        () -> {
                          String requestBody = readRequestBody(ctx.getRequestBody());
                          bodyConsumer(INDEXED_CHILD_FROM_REQUEST_BODY, requestBody);
                          sendResponse(
                              ctx, INDEXED_CHILD_FROM_REQUEST_BODY.getStatus(), requestBody);
                        }));
    contexts.add(context);
    context =
        server.createContext(
            CAPTURE_HEADERS.getPath(),
            ctx ->
                testing()
                    .runWithSpan(
                        "controller",
                        () ->
                            sendResponse(
                                ctx,
                                CAPTURE_HEADERS.getStatus(),
                                singletonMap(
                                    "X-Test-Response",
                                    ctx.getRequestHeaders().getFirst("X-Test-Request")),
                                CAPTURE_HEADERS.getBody())));
    contexts.add(context);
    context =
        server.createContext(
            EXCEPTION.getPath(),
            ctx ->
                testing()
                    .runWithSpan(
                        "controller",
                        () -> {
                          sendResponse(ctx, EXCEPTION.getStatus(), EXCEPTION.getBody());
                          throw new IllegalStateException(EXCEPTION.getBody());
                        }));
    contexts.add(context);
    context =
        server.createContext(
            "/", ctx -> sendResponse(ctx, NOT_FOUND.getStatus(), NOT_FOUND.getBody()));
    contexts.add(context);

    configureContexts(contexts);
    server.start();

    return server;
  }

  @Override
  protected void stopServer(HttpServer server) {
    Executor executor = server.getExecutor();
    server.stop(0);
    if (executor instanceof ExecutorService) {
      ((ExecutorService) executor).shutdown();
    }
  }

  @Override
  protected void configure(HttpServerTestOptions options) {
    options.useModuleInstrumentationName();
    // filter isn't called for non-standard method
    options.disableTestNonStandardHttpMethod();
    options.setTestHttpPipelining(
        Double.parseDouble(System.getProperty("java.specification.version")) >= 21);
    options.setTestHttpBodyPipelining(
        Double.parseDouble(System.getProperty("java.specification.version")) >= 21);
    options.setExpectedHttpRoute((endpoint, method) -> {
      if (NOT_FOUND.equals(endpoint)) {
        return "/";
      }
      return expectedHttpRoute(endpoint, method);
    });
  }

  public static boolean isTestSpan(SpanData span) {
    return span.getKind() == SpanKind.INTERNAL
        && (span.getName().equals("controller")
            || span.getName().equals("body-consumer")
            || span.getName().startsWith("client "));
  }

  public static SpanScopeExpectation scopeExpectation() {
    return SpanScopeExpectation.builder()
        .useModuleScope()
        .useTestScopeForSpans(AbstractJavaHttpServerTest::isTestSpan)
        .build();
  }
}
