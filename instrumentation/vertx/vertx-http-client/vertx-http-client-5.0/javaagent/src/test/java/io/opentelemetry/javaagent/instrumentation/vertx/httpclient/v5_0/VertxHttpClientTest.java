/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v5_0;

import static io.opentelemetry.api.trace.SpanKind.CLIENT;
import static io.opentelemetry.api.trace.SpanKind.INTERNAL;
import static io.opentelemetry.api.trace.SpanKind.SERVER;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static java.nio.charset.StandardCharsets.US_ASCII;
import static java.util.Collections.emptySet;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientResult;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.vertx.core.Context;
import io.vertx.core.Future;
import io.vertx.core.Vertx;
import io.vertx.core.VertxOptions;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpClientResponse;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.http.HttpServerResponse;
import io.vertx.core.http.HttpVersion;
import io.vertx.core.http.RequestOptions;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class VertxHttpClientTest extends AbstractHttpClientTest<Future<HttpClientRequest>> {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpClientInstrumentationExtension.forAgent();

  private final Vertx vertx = Vertx.vertx(new VertxOptions());
  private final HttpClient httpClient = buildClient(vertx);

  private static HttpClient buildClient(Vertx vertx) {
    HttpClientOptions clientOptions =
        new HttpClientOptions().setConnectTimeout(Math.toIntExact(CONNECTION_TIMEOUT.toMillis()));
    return vertx.createHttpClient(clientOptions);
  }

  @AfterAll
  void closeVertx() {
    vertx.close();
  }

  @Override
  public Future<HttpClientRequest> buildRequest(
      String method, URI uri, Map<String, String> headers) {
    RequestOptions requestOptions =
        new RequestOptions().setMethod(HttpMethod.valueOf(method)).setAbsoluteURI(uri.toString());
    headers.forEach(requestOptions::putHeader);
    return httpClient.request(requestOptions);
  }

  private static CompletableFuture<Integer> sendRequest(Future<HttpClientRequest> request) {
    CompletableFuture<Integer> future = new CompletableFuture<>();

    request
        .compose(req ->
            req.send()
                .onComplete(asyncResult -> {
                  if (asyncResult.succeeded()) {
                    future.complete(asyncResult.result().statusCode());
                  } else {
                    future.completeExceptionally(asyncResult.cause());
                  }
                }))
        .onFailure(future::completeExceptionally);

    return future;
  }

  @Override
  public int sendRequest(
      Future<HttpClientRequest> request, String method, URI uri, Map<String, String> headers)
      throws Exception {
    // Vertx doesn't seem to provide any synchronous API so bridge through a callback
    return sendRequest(request).get(30, SECONDS);
  }

  @Override
  public void sendRequestWithCallback(
      Future<HttpClientRequest> request,
      String method,
      URI uri,
      Map<String, String> headers,
      HttpClientResult httpClientResult) {
    sendRequest(request)
        .whenComplete((status, throwable) -> httpClientResult.complete(() -> status, throwable));
  }

  @ParameterizedTest
  @CsvSource({
    "HTTP_1_1,end",
    "HTTP_1_1,server-close",
    "HTTP_1_1,client-reset",
    "HTTP_1_1,client-cancel",
    "HTTP_1_1,callback-throws",
    "HTTP_2,end",
    "HTTP_2,server-close",
    "HTTP_2,client-reset",
    "HTTP_2,client-cancel",
    "HTTP_2,callback-throws"
  })
  void spanEndsWithResponseBody(HttpVersion version, String completion) throws Exception {
    if (completion.equals("client-cancel")) {
      assumeTrue(
          Arrays.stream(HttpClientRequest.class.getMethods())
              .anyMatch(method -> method.getName().equals("cancel")));
    }
    CompletableFuture<HttpServerRequest> pendingResponse = new CompletableFuture<>();
    HttpServer server = vertx.createHttpServer();
    HttpClient client =
        vertx.createHttpClient(
            new HttpClientOptions()
                .setProtocolVersion(version)
                .setHttp2ClearTextUpgrade(false)
                .setUseAlpn(false));
    try {
      server
          .requestHandler(request -> {
            HttpServerResponse response = request.response().setChunked(true);
            response.write("partial");
            pendingResponse.complete(request);
          })
          .listen(0, "localhost")
          .toCompletionStage()
          .toCompletableFuture()
          .get(30, SECONDS);
      HttpClientRequest request =
          client
              .request(HttpMethod.GET, server.actualPort(), "localhost", "/delayed")
              .toCompletionStage()
              .toCompletableFuture()
              .get(30, SECONDS);
      CompletableFuture<Context> headers = new CompletableFuture<>();
      CompletableFuture<Void> data = new CompletableFuture<>();
      CompletableFuture<Throwable> completed = new CompletableFuture<>();
      AtomicInteger dataCount = new AtomicInteger();
      ConcurrentLinkedQueue<String> callbacks = new ConcurrentLinkedQueue<>();
      testing.runWithSpan(
          "parent",
          () -> {
            request
                .response()
                .onComplete(result -> {
                  if (result.failed()) {
                    headers.completeExceptionally(result.cause());
                    return;
                  }
                  testing.runWithSpan("headers", () -> {});
                  HttpClientResponse response = result.result();
                  response.handler(ignored -> {
                    int index = dataCount.incrementAndGet();
                    String name = "data-" + index;
                    testing.runWithSpan(name, () -> {});
                    callbacks.add(name);
                    if (index == 1) {
                      data.complete(null);
                      if (completion.equals("callback-throws")) {
                        throw new IllegalStateException("application callback failure");
                      }
                    }
                  });
                  response.endHandler(ignored -> {
                    testing.runWithSpan("end", () -> {});
                    callbacks.add("end");
                    completed.complete(null);
                  });
                  response.exceptionHandler(throwable -> {
                    response.exceptionHandler(null);
                    testing.runWithSpan("failure", () -> {});
                    callbacks.add("failure");
                    completed.complete(throwable);
                  });
                  headers.complete(Vertx.currentContext());
                });
            request.end();
          });
      Context clientContext = headers.get(30, SECONDS);
      data.get(30, SECONDS);
      assertThat(testing.spans()).noneMatch(span -> span.getKind() == CLIENT);
      if (completion.equals("client-reset")) {
        Future<Void> reset =
            version == HttpVersion.HTTP_1_1
                ? resetWhileEventLoopBlocked(request, clientContext)
                : request.reset(8);
        reset.toCompletionStage().toCompletableFuture().get(30, SECONDS);
      } else if (completion.equals("client-cancel")) {
        Future<?> cancellation =
            (Future<?>) HttpClientRequest.class.getMethod("cancel").invoke(request);
        assertThat(cancellation.toCompletionStage().toCompletableFuture().get(30, SECONDS))
            .isEqualTo(true);
      } else {
        HttpServerRequest serverRequest = pendingResponse.get(30, SECONDS);
        vertx.runOnContext(ignored -> {
          if (completion.equals("end") || completion.equals("callback-throws")) {
            serverRequest.response().end("rest");
          } else {
            serverRequest.connection().close();
          }
        });
        Throwable failure = completed.get(30, SECONDS);
        if (completion.equals("end") || completion.equals("callback-throws")) {
          assertThat(failure).isNull();
        } else {
          assertThat(failure).isNotNull();
        }
      }
      CompletableFuture<Void> callbacksDrained = new CompletableFuture<>();
      clientContext.runOnContext(ignored -> callbacksDrained.complete(null));
      callbacksDrained.get(30, SECONDS);
      if (completion.equals("end") || completion.equals("callback-throws")) {
        assertThat(dataCount.get()).isGreaterThanOrEqualTo(2);
      }
      List<String> observedCallbacks = new ArrayList<>(callbacks);
      testing.waitAndAssertTraces(trace -> {
        List<Consumer<SpanDataAssert>> assertions = new ArrayList<>();
        assertions.add(span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent());
        assertions.add(span ->
            span.hasKind(CLIENT)
                .hasParent(trace.getSpan(0))
                .hasStatus(
                    completion.equals("end") || completion.equals("callback-throws")
                        ? StatusData.unset()
                        : StatusData.error()));
        if (version == HttpVersion.HTTP_1_1) {
          assertions.add(span -> span.hasKind(SERVER).hasParent(trace.getSpan(1)));
        }
        assertions.add(span -> span.hasName("headers").hasParent(trace.getSpan(0)));
        for (String callback : observedCallbacks) {
          assertions.add(span -> span.hasName(callback).hasParent(trace.getSpan(0)));
        }
        trace.hasSpansSatisfyingExactly(assertions);
      });
      assertThat(testing.spans())
          .filteredOn(span -> span.getKind() == CLIENT)
          .singleElement()
          .satisfies(span ->
              assertThat(span.getAttributes().get(HTTP_RESPONSE_STATUS_CODE)).isEqualTo(200L));
    } finally {
      try {
        client.close().toCompletionStage().toCompletableFuture().get(30, SECONDS);
      } finally {
        server.close().toCompletionStage().toCompletableFuture().get(30, SECONDS);
      }
    }
  }

  private static Future<Void> resetWhileEventLoopBlocked(
      HttpClientRequest request, Context clientContext) throws Exception {
    CountDownLatch blocked = new CountDownLatch(1);
    CountDownLatch released = new CountDownLatch(1);
    clientContext.runOnContext(ignored -> {
      blocked.countDown();
      try {
        released.await(30, SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    });
    try {
      assertThat(blocked.await(30, SECONDS)).isTrue();
      Future<Void> reset = request.reset(8);
      assertThat(reset.isComplete()).isFalse();
      assertThat(testing.spans()).noneMatch(span -> span.getKind() == CLIENT);
      return reset;
    } finally {
      released.countDown();
    }
  }

  @ParameterizedTest
  @CsvSource({"200", "201", "407"})
  void http2ConnectResponseBoundary(int status) throws Exception {
    CompletableFuture<HttpServerResponse> pendingResponse = new CompletableFuture<>();
    HttpServer server = vertx.createHttpServer();
    HttpClient client =
        vertx.createHttpClient(
            new HttpClientOptions()
                .setProtocolVersion(HttpVersion.HTTP_2)
                .setHttp2ClearTextUpgrade(false));
    try {
      server
          .requestHandler(request -> {
            HttpServerResponse response = request.response().setStatusCode(status).setChunked(true);
            response.write("partial");
            pendingResponse.complete(response);
          })
          .listen(0, "localhost")
          .toCompletionStage()
          .toCompletableFuture()
          .get(30, SECONDS);
      HttpClientRequest request =
          client
              .request(HttpMethod.CONNECT, server.actualPort(), "localhost", "/")
              .toCompletionStage()
              .toCompletableFuture()
              .get(30, SECONDS);
      CompletableFuture<Void> bodyReceived = new CompletableFuture<>();
      CompletableFuture<Void> bodyEnded = new CompletableFuture<>();
      testing.runWithSpan(
          "parent",
          () -> {
            request
                .response()
                .onSuccess(response -> {
                  response.handler(buffer -> bodyReceived.complete(null));
                  response.endHandler(ignored -> bodyEnded.complete(null));
                });
            request.end();
          });
      bodyReceived.get(30, SECONDS);
      if (status == 200) {
        testing.waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
                span -> span.hasKind(CLIENT).hasParent(trace.getSpan(0))));
      } else {
        assertThat(testing.spans()).noneMatch(span -> span.getKind() == CLIENT);
      }
      HttpServerResponse response = pendingResponse.get(30, SECONDS);
      vertx.runOnContext(ignored -> response.end());
      bodyEnded.get(30, SECONDS);
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
              span ->
                  span.hasKind(CLIENT)
                      .hasParent(trace.getSpan(0))
                      .hasStatus(status == 407 ? StatusData.error() : StatusData.unset())));
    } finally {
      try {
        client.close().toCompletionStage().toCompletableFuture().get(30, SECONDS);
      } finally {
        server.close().toCompletionStage().toCompletableFuture().get(30, SECONDS);
      }
    }
  }

  @ParameterizedTest
  @CsvSource({"false", "true"})
  void ordinaryUpgradeEndsAtResponseEnd(boolean send) throws Exception {
    CountDownLatch switchProtocol = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    try (ServerSocket server = new ServerSocket(0)) {
      CompletableFuture<Void> peer =
          CompletableFuture.runAsync(() -> {
            try (Socket socket = server.accept()) {
              InputStream input = socket.getInputStream();
              byte[] terminator = "\r\n\r\n".getBytes(US_ASCII);
              int matched = 0;
              while (matched < terminator.length) {
                int next = input.read();
                if (next == -1) {
                  throw new IllegalStateException("Request headers ended prematurely");
                }
                matched = next == terminator[matched] ? matched + 1 : 0;
              }
              OutputStream output = socket.getOutputStream();
              output.write(
                  ("HTTP/1.1 100 Continue\r\n\r\n"
                          + "HTTP/1.1 103 Early Hints\r\nLink: </style.css>\r\n\r\n")
                      .getBytes(US_ASCII));
              output.flush();
              if (!switchProtocol.await(30, SECONDS)) {
                throw new IllegalStateException("Protocol switch was not released");
              }
              output.write(
                  ("HTTP/1.1 101 Switching Protocols\r\n"
                          + "Connection: Upgrade\r\nUpgrade: example\r\n\r\n")
                      .getBytes(US_ASCII));
              output.flush();
              release.await(30, SECONDS);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
              throw new IllegalStateException(e);
            } catch (IOException e) {
              throw new IllegalStateException(e);
            }
          });
      try {
        HttpClientRequest request =
            httpClient
                .request(HttpMethod.GET, server.getLocalPort(), "localhost", "/")
                .toCompletionStage()
                .toCompletableFuture()
                .get(30, SECONDS);
        request.putHeader("Connection", "Upgrade").putHeader("Upgrade", "example");
        CompletableFuture<Void> continued = new CompletableFuture<>();
        CompletableFuture<Void> earlyHints = new CompletableFuture<>();
        CompletableFuture<Void> ended = new CompletableFuture<>();
        request.continueHandler(ignored -> continued.complete(null));
        request.earlyHintsHandler(ignored -> earlyHints.complete(null));
        testing.runWithSpan(
            "parent",
            () -> {
              Future<HttpClientResponse> response = send ? request.send() : request.response();
              response.onSuccess(value -> value.endHandler(ignored -> ended.complete(null)));
              if (!send) {
                request.end();
              }
            });
        continued.get(30, SECONDS);
        earlyHints.get(30, SECONDS);
        assertThat(testing.spans()).noneMatch(span -> span.getKind() == CLIENT);
        switchProtocol.countDown();
        ended.get(30, SECONDS);
        testing.waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
                span -> span.hasKind(CLIENT).hasParent(trace.getSpan(0))));
        assertThat(testing.spans())
            .filteredOn(span -> span.getKind() == CLIENT)
            .singleElement()
            .satisfies(span ->
                assertThat(span.getAttributes().get(HTTP_RESPONSE_STATUS_CODE)).isEqualTo(101L));
      } finally {
        switchProtocol.countDown();
        release.countDown();
        peer.get(30, SECONDS);
      }
    }
  }

  @ParameterizedTest
  @CsvSource({"CONNECT,200", "GET,101", "CONNECT,201", "CONNECT,407"})
  void http1ConnectResponseBoundary(HttpMethod method, int status) throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    try (ServerSocket server = new ServerSocket(0)) {
      CompletableFuture<Void> peer =
          CompletableFuture.runAsync(() -> {
            try (Socket socket = server.accept()) {
              InputStream input = socket.getInputStream();
              byte[] terminator = "\r\n\r\n".getBytes(US_ASCII);
              int matched = 0;
              while (matched < terminator.length) {
                int next = input.read();
                if (next == -1) {
                  throw new IllegalStateException("Request headers ended prematurely");
                }
                matched = next == terminator[matched] ? matched + 1 : 0;
              }
              OutputStream output = socket.getOutputStream();
              String headers =
                  status == 101
                      ? "HTTP/1.1 101 Switching Protocols\r\nConnection: Upgrade\r\n"
                          + "Upgrade: example\r\n\r\n"
                      : "HTTP/1.1 " + status + " Response\r\nContent-Length: 1\r\n\r\n";
              output.write(headers.getBytes(US_ASCII));
              output.flush();
              release.await(30, SECONDS);
              if (status != 101 && status != 200) {
                output.write('x');
                output.flush();
              }
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
              throw new IllegalStateException(e);
            } catch (IOException e) {
              throw new IllegalStateException(e);
            }
          });
      try {
        HttpClientRequest request =
            httpClient
                .request(method, server.getLocalPort(), "localhost", "/")
                .toCompletionStage()
                .toCompletableFuture()
                .get(30, SECONDS);
        if (method == HttpMethod.GET) {
          request.putHeader("Connection", "Upgrade").putHeader("Upgrade", "example");
        }
        CompletableFuture<HttpClientResponse> headers = new CompletableFuture<>();
        CompletableFuture<Void> ended = new CompletableFuture<>();
        boolean switchAccepted = status == 200 || status == 101;
        testing.runWithSpan(
            "parent",
            () -> {
              Future<HttpClientResponse> response =
                  switchAccepted ? request.connect() : request.response();
              response
                  .onSuccess(value -> {
                    testing.runWithSpan("headers", () -> {});
                    if (!switchAccepted) {
                      value.handler(buffer -> {});
                      value.endHandler(ignored -> ended.complete(null));
                    }
                    headers.complete(value);
                  })
                  .onFailure(headers::completeExceptionally);
              if (!switchAccepted) {
                request.end();
              }
            });
        assertThat(headers.get(30, SECONDS).statusCode()).isEqualTo(status);
        assertThat(testing.spans())
            .noneMatch(span ->
                span.getKind() == CLIENT
                    && span.getInstrumentationScopeInfo()
                        .getName()
                        .equals("io.opentelemetry.vertx-http-client-5.0"));
        release.countDown();
        if (!switchAccepted) {
          ended.get(30, SECONDS);
          testing.waitAndAssertTraces(trace ->
              trace.hasSpansSatisfyingExactly(
                  span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
                  span -> span.hasKind(CLIENT).hasParent(trace.getSpan(0)),
                  span -> span.hasName("headers").hasParent(trace.getSpan(0))));
        }
      } finally {
        release.countDown();
        peer.get(30, SECONDS);
      }
    }
  }

  // Regression test for
  // https://github.com/open-telemetry/opentelemetry-java-instrumentation/issues/19289
  // Drives a single request through sendHead() followed by end(), which are two separate
  // write-triggering calls. The instrumentation must start a span and inject the trace context
  // exactly once, on the first call. Before the fix it re-started a span and re-injected on end(),
  // which left the exported client span different from the context propagated to the server, so
  // the server span was parented to a client span that was never exported. Asserting the full
  // parent -> client -> server chain therefore fails on the old behavior and passes with the fix.
  //
  // sendHead() is deprecated for removal in Vert.x 5, but it is called deliberately here: it is one
  // of the two write-triggering methods the instrumentation advice hooks alongside end(), so it is
  // exactly the code path this regression test needs to exercise.
  @SuppressWarnings({"deprecation", "removal"})
  @Test
  void injectsContextOnceWhenSendHeadPrecedesEnd() throws Exception {
    URI uri = resolveAddress("/success");
    RequestOptions requestOptions =
        new RequestOptions().setMethod(HttpMethod.GET).setAbsoluteURI(uri.toString());

    int responseCode =
        testing.runWithSpan(
            "parent",
            () -> {
              HttpClientRequest request =
                  httpClient
                      .request(requestOptions)
                      .toCompletionStage()
                      .toCompletableFuture()
                      .get(30, SECONDS);

              CompletableFuture<Integer> result = new CompletableFuture<>();
              request
                  .response()
                  .onComplete(asyncResult -> {
                    if (asyncResult.succeeded()) {
                      result.complete(asyncResult.result().statusCode());
                    } else {
                      result.completeExceptionally(asyncResult.cause());
                    }
                  });

              // Flush the request head before ending the request, so the headers (and the injected
              // trace context) are written on sendHead() and end() is a genuine second call.
              request.sendHead().toCompletionStage().toCompletableFuture().get(30, SECONDS);
              request.end();

              return result.get(30, SECONDS);
            });

    assertThat(responseCode).isEqualTo(200);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
            span -> span.hasKind(CLIENT).hasParent(trace.getSpan(0)),
            span -> span.hasKind(SERVER).hasParent(trace.getSpan(1))));
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    optionsBuilder.spanEndsAfterBody();
    optionsBuilder.disableTestRedirects();
    optionsBuilder.disableTestReusedRequest();
    optionsBuilder.disableTestHttps();
    optionsBuilder.disableTestReadTimeout();
    optionsBuilder.setHttpAttributes(VertxHttpClientTest::getHttpAttributes);
    optionsBuilder.setExpectedClientSpanNameMapper(VertxHttpClientTest::getExpectedClientSpanName);

    optionsBuilder.setSingleConnectionFactory(VertxSingleConnection::new);

    // Disable remote connection tests on Windows due to vertx creating extra spans
    if (OS.WINDOWS.isCurrentOs()) {
      optionsBuilder.setTestRemoteConnection(false);
    }
  }

  private static Set<AttributeKey<?>> getHttpAttributes(URI uri) {
    String uriString = uri.toString();
    // http://localhost:61/ => unopened port, http://192.0.2.1/ => non routable address
    if ("http://localhost:61/".equals(uriString) || "http://192.0.2.1/".equals(uriString)) {
      return emptySet();
    }
    return HttpClientTestOptions.DEFAULT_HTTP_ATTRIBUTES;
  }

  private static String getExpectedClientSpanName(URI uri, String method) {
    switch (uri.toString()) {
      case "http://localhost:61/": // unopened port
      case "http://192.0.2.1/": // non routable address
        return "CONNECT";
      default:
        return HttpClientTestOptions.DEFAULT_EXPECTED_CLIENT_SPAN_NAME_MAPPER.apply(uri, method);
    }
  }
}
