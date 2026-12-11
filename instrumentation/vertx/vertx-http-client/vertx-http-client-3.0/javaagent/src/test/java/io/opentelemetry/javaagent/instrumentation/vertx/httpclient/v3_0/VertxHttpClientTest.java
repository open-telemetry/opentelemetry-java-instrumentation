/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vertx.httpclient.v3_0;

import static io.opentelemetry.api.trace.SpanKind.CLIENT;
import static io.opentelemetry.api.trace.SpanKind.INTERNAL;
import static io.opentelemetry.api.trace.SpanKind.SERVER;
import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.semconv.NetworkAttributes.NETWORK_PROTOCOL_VERSION;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_ADDRESS;
import static io.opentelemetry.semconv.ServerAttributes.SERVER_PORT;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.instrumentation.test.utils.PortUtils;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientResult;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.instrumentation.testing.junit.http.SingleConnection;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.vertx.core.Vertx;
import io.vertx.core.VertxOptions;
import io.vertx.core.http.HttpClient;
import io.vertx.core.http.HttpClientOptions;
import io.vertx.core.http.HttpClientRequest;
import io.vertx.core.http.HttpMethod;
import io.vertx.core.http.HttpServer;
import io.vertx.core.http.HttpServerResponse;
import java.net.URI;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class VertxHttpClientTest extends AbstractHttpClientTest<HttpClientRequest> {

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
  public HttpClientRequest buildRequest(String method, URI uri, Map<String, String> headers) {
    HttpClientRequest request = httpClient.requestAbs(HttpMethod.valueOf(method), uri.toString());
    headers.forEach(request::putHeader);
    return request;
  }

  private static CompletableFuture<Integer> sendRequest(HttpClientRequest request) {
    CompletableFuture<Integer> future = new CompletableFuture<>();
    request
        .handler(response -> future.complete(response.statusCode()))
        .exceptionHandler(future::completeExceptionally)
        .end();
    return future;
  }

  @Override
  public int sendRequest(
      HttpClientRequest request, String method, URI uri, Map<String, String> headers)
      throws Exception {
    // Vertx doesn't seem to provide any synchronous API so bridge through a callback
    return sendRequest(request).get(30, SECONDS);
  }

  @Override
  public void sendRequestWithCallback(
      HttpClientRequest request,
      String method,
      URI uri,
      Map<String, String> headers,
      HttpClientResult httpClientResult) {
    sendRequest(request)
        .whenComplete((status, throwable) -> httpClientResult.complete(() -> status, throwable));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void spanEndsWithResponseBody(boolean fail) throws Exception {
    CompletableFuture<HttpServerResponse> pendingResponse = new CompletableFuture<>();
    CompletableFuture<HttpServer> listening = new CompletableFuture<>();
    // Vert.x 3.0 does not expose the actual port after binding to port 0.
    int port = PortUtils.findOpenPort();
    HttpServer server = vertx.createHttpServer();
    try {
      server
          .requestHandler(request -> {
            HttpServerResponse response = request.response().setChunked(true);
            response.write("partial");
            pendingResponse.complete(response);
          })
          .listen(
              port,
              "localhost",
              result -> {
                if (result.succeeded()) {
                  listening.complete(result.result());
                } else {
                  listening.completeExceptionally(result.cause());
                }
              });
      listening.get(30, SECONDS);

      CompletableFuture<Void> headers = new CompletableFuture<>();
      CompletableFuture<Throwable> completed = new CompletableFuture<>();
      testing.runWithSpan(
          "parent",
          () -> {
            httpClient
                .request(HttpMethod.GET, port, "localhost", "/delayed")
                .handler(response -> {
                  testing.runWithSpan("headers", () -> {});
                  response.handler(ignored -> {});
                  response.endHandler(ignored -> {
                    // Vert.x 3.0 can deliver the end handler twice. Probe the first completion.
                    if (!completed.isDone()) {
                      testing.runWithSpan("terminal", () -> {});
                      completed.complete(null);
                    }
                  });
                  response.exceptionHandler(throwable -> {
                    if (!completed.isDone()) {
                      testing.runWithSpan("terminal", () -> {});
                      completed.complete(throwable);
                    }
                  });
                  headers.complete(null);
                })
                .exceptionHandler(headers::completeExceptionally)
                .end();
            testing.runWithSpan("after request end", () -> {});
          });

      headers.get(30, SECONDS);
      assertThat(testing.spans()).noneMatch(span -> span.getKind() == CLIENT);

      HttpServerResponse response = pendingResponse.get(30, SECONDS);
      vertx.runOnContext(ignored -> {
        if (fail) {
          response.close();
        } else {
          response.end("rest");
        }
      });
      Throwable failure = completed.get(30, SECONDS);
      if (fail) {
        assertThat(failure).isNotNull();
      } else {
        assertThat(failure).isNull();
      }

      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactlyInAnyOrder(
              span -> span.hasName("parent").hasKind(INTERNAL).hasNoParent(),
              span ->
                  span.hasKind(CLIENT)
                      .hasParent(trace.getSpan(0))
                      .hasStatus(fail ? StatusData.error() : StatusData.unset()),
              span -> span.hasKind(SERVER).hasParent(trace.getSpan(1)),
              span -> span.hasName("after request end").hasParent(trace.getSpan(0)),
              span -> span.hasName("headers").hasParent(trace.getSpan(0)),
              span -> span.hasName("terminal").hasParent(trace.getSpan(0))));
    } finally {
      CompletableFuture<Void> closed = new CompletableFuture<>();
      server.close(result -> {
        if (result.succeeded()) {
          closed.complete(null);
        } else {
          closed.completeExceptionally(result.cause());
        }
      });
      closed.get(30, SECONDS);
    }
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    optionsBuilder.spanEndsAfterBody();
    optionsBuilder.disableTestRedirects();
    optionsBuilder.disableTestReusedRequest();
    optionsBuilder.disableTestHttps();
    optionsBuilder.disableTestReadTimeout();
    optionsBuilder.disableTestNonStandardHttpMethod();

    optionsBuilder.setHttpAttributes(uri -> {
      Set<AttributeKey<?>> attributes =
          new HashSet<>(HttpClientTestOptions.DEFAULT_HTTP_ATTRIBUTES);
      attributes.remove(NETWORK_PROTOCOL_VERSION);
      attributes.remove(SERVER_ADDRESS);
      attributes.remove(SERVER_PORT);
      return attributes;
    });

    optionsBuilder.setSingleConnectionFactory(VertxHttpClientTest::createSingleConnection);
  }

  private static SingleConnection createSingleConnection(String host, int port) {
    // This test fails on Vert.x 3.0 and only works starting from 3.1
    // Most probably due to https://github.com/eclipse-vertx/vert.x/pull/1126
    boolean shouldRun = testLatestDeps();
    return shouldRun ? new VertxSingleConnection(host, port) : null;
  }
}
