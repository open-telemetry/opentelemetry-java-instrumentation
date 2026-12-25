/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.testing.junit.http;

import static io.opentelemetry.api.trace.SpanKind.SERVER;
import static io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest.TEST_REQUEST_HEADER;
import static io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest.TEST_RESPONSE_HEADER;
import static io.opentelemetry.testing.internal.armeria.common.MediaType.PLAIN_TEXT_UTF_8;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanBuilder;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.api.trace.Tracer;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.test.server.http.RequestContextGetter;
import io.opentelemetry.testing.internal.armeria.common.HttpData;
import io.opentelemetry.testing.internal.armeria.common.HttpResponse;
import io.opentelemetry.testing.internal.armeria.common.HttpResponseWriter;
import io.opentelemetry.testing.internal.armeria.common.HttpStatus;
import io.opentelemetry.testing.internal.armeria.common.ResponseHeaders;
import io.opentelemetry.testing.internal.armeria.common.ResponseHeadersBuilder;
import io.opentelemetry.testing.internal.armeria.server.ServerBuilder;
import io.opentelemetry.testing.internal.armeria.server.logging.LoggingService;
import io.opentelemetry.testing.internal.armeria.testing.junit5.server.ServerExtension;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.KeyManagerFactory;

public class HttpClientTestServer extends ServerExtension {

  private final OpenTelemetry openTelemetry;
  private final Tracer tracer;
  private final AtomicReference<CompletableFuture<Void>> nextRequestCompletion =
      new AtomicReference<>();

  public HttpClientTestServer(OpenTelemetry openTelemetry) {
    this.openTelemetry = openTelemetry;
    tracer = openTelemetry.getTracer("test");
  }

  @Override
  protected void configure(ServerBuilder sb) throws Exception {
    KeyStore keystore = KeyStore.getInstance("PKCS12");
    try (InputStream in =
        Files.newInputStream(Paths.get(System.getProperty("javax.net.ssl.trustStore")))) {
      keystore.load(in, "testing".toCharArray());
    }
    KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    kmf.init(keystore, "testing".toCharArray());

    sb.http(0)
        .https(0)
        .tls(kmf)
        // not cleaning idle connections so eagerly helps minimize failures in HTTP client tests
        .idleTimeout(Duration.ofSeconds(60))
        .service(
            "/success",
            (ctx, req) -> {
              ResponseHeadersBuilder headers = ResponseHeaders.builder(HttpStatus.OK);
              String testRequestId = req.headers().get("test-request-id");
              if (testRequestId != null) {
                headers.set("test-request-id", testRequestId);
              }
              String capturedHeader = req.headers().get(TEST_REQUEST_HEADER);
              if (capturedHeader != null) {
                headers.set(TEST_RESPONSE_HEADER, capturedHeader);
              }
              return HttpResponse.of(headers.build(), HttpData.ofAscii("Hello."));
            })
        .service(
            "/client-error",
            (ctx, req) -> HttpResponse.of(HttpStatus.BAD_REQUEST, PLAIN_TEXT_UTF_8, "Invalid RQ"))
        .service(
            "/error",
            (ctx, req) ->
                HttpResponse.of(HttpStatus.INTERNAL_SERVER_ERROR, PLAIN_TEXT_UTF_8, "Sorry."))
        .service("/redirect", (ctx, req) -> HttpResponse.ofRedirect(HttpStatus.FOUND, "/success"))
        .service(
            "/another-redirect",
            (ctx, req) -> HttpResponse.ofRedirect(HttpStatus.FOUND, "/redirect"))
        .service(
            "/circular-redirect",
            (ctx, req) -> HttpResponse.ofRedirect(HttpStatus.FOUND, "/circular-redirect"))
        .service(
            "/secured",
            (ctx, req) -> {
              String auth = req.headers().get(AbstractHttpClientTest.BASIC_AUTH_KEY);
              if (auth != null && auth.equals(AbstractHttpClientTest.BASIC_AUTH_VAL)) {
                return HttpResponse.of(
                    HttpStatus.OK, PLAIN_TEXT_UTF_8, "secured string under basic auth");
              }
              return HttpResponse.of(HttpStatus.UNAUTHORIZED, PLAIN_TEXT_UTF_8, "Unauthorized");
            })
        .service("/to-secured", (ctx, req) -> HttpResponse.ofRedirect(HttpStatus.FOUND, "/secured"))
        .service(
            "/read-timeout",
            (ctx, req) ->
                HttpResponse.delayed(HttpResponse.of(HttpStatus.OK), Duration.ofSeconds(20)))
        .service(
            "/long-request",
            (ctx, req) -> {
              HttpResponseWriter writer = HttpResponse.streaming();
              writer.write(ResponseHeaders.of(HttpStatus.OK));
              writer.write(HttpData.ofUtf8("Hello"));

              long delay = SECONDS.toMillis(1);
              String delayString = req.headers().get("delay");
              if (delayString != null) {
                delay = Long.parseLong(delayString);
              }
              ctx.eventLoop()
                  .schedule(
                      () -> {
                        writer.write(HttpData.ofUtf8("World"));
                        writer.close();
                      },
                      delay,
                      MILLISECONDS);

              return writer;
            })
        .service(
            "/hello/{name}",
            (ctx, req) -> {
              String name = ctx.pathParam("name");
              return HttpResponse.of("Hello, %s!", name != null ? name : "unknown");
            })
        .decorator((delegate, ctx, req) -> {
          CompletableFuture<Void> requestCompletion = nextRequestCompletion.getAndSet(null);
          for (String field : openTelemetry.getPropagators().getTextMapPropagator().fields()) {
            if (req.headers().getAll(field).size() > 1) {
              throw new AssertionError((Object) ("more than one " + field + " header present"));
            }
          }
          SpanBuilder spanBuilder =
              tracer
                  .spanBuilder("test-http-server")
                  .setSpanKind(SERVER)
                  .setParent(
                      openTelemetry
                          .getPropagators()
                          .getTextMapPropagator()
                          .extract(Context.current(), ctx, RequestContextGetter.INSTANCE));

          String traceRequestId = req.headers().get("test-request-id");
          if (traceRequestId != null) {
            spanBuilder.setAttribute("test.request.id", Integer.parseInt(traceRequestId));
          }
          Span span = spanBuilder.startSpan();
          ctx.log()
              .whenComplete()
              .thenAccept(log -> {
                Throwable error = log.responseCause();
                if (error != null) {
                  span.recordException(error);
                  span.setStatus(StatusCode.ERROR);
                }
                span.end();
              })
              .whenComplete((unused, error) -> {
                if (requestCompletion != null) {
                  if (error == null) {
                    requestCompletion.complete(null);
                  } else {
                    requestCompletion.completeExceptionally(error);
                  }
                }
              });

          // this header is set by java http client http/2 tests
          // we delay the response a bit to ensure that client can send the full request before
          // it receives the response
          // this is a workaround for http/2 tests failing with java.io.IOException: RST_STREAM
          // received
          boolean delay = req.headers().get("java-http-client-http2") != null;

          HttpResponse response = delegate.serve(ctx, req);
          return delay ? HttpResponse.delayed(response, Duration.ofMillis(10)) : response;
        })
        .decorator(LoggingService.newDecorator());
  }

  CompletableFuture<Void> expectRequestCompletion() {
    CompletableFuture<Void> completion = new CompletableFuture<>();
    nextRequestCompletion.set(completion);
    return completion;
  }

  public URI resolveAddress(String path) {
    return URI.create("http://localhost:" + httpPort() + path);
  }

  public URI resolveHttpsAddress(String path) {
    return URI.create("https://localhost:" + httpsPort() + path);
  }
}
