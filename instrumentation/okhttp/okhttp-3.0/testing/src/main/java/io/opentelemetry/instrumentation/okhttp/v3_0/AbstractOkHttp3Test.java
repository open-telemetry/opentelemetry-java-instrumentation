/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0;

import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static java.util.Collections.emptyMap;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.stream.Collectors.toList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientResult;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.sdk.testing.assertj.TraceAssert;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Headers;
import okhttp3.Interceptor;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okhttp3.internal.http.HttpMethod;
import okio.BufferedSink;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public abstract class AbstractOkHttp3Test extends AbstractHttpClientTest<Request> {

  private static final ContextKey<String> CALLER_VALUE = ContextKey.named("caller-value");

  protected final Call.Factory client = createCallFactory(getClientBuilder(false));
  private final Call.Factory clientWithReadTimeout = createCallFactory(getClientBuilder(true));

  protected abstract Call.Factory createCallFactory(OkHttpClient.Builder clientBuilder);

  protected boolean configureHandoff(OkHttpClient.Builder clientBuilder) {
    return false;
  }

  private static OkHttpClient.Builder getClientBuilder(boolean withReadTimeout) {
    OkHttpClient.Builder builder =
        new OkHttpClient.Builder().connectTimeout(CONNECTION_TIMEOUT.toMillis(), MILLISECONDS);
    if (withReadTimeout) {
      builder
          // don't want retries on time outs
          .retryOnConnectionFailure(false)
          .readTimeout(READ_TIMEOUT.toMillis(), MILLISECONDS);
    }
    return builder;
  }

  @Override
  public Request buildRequest(String method, URI uri, Map<String, String> headers)
      throws Exception {
    RequestBody body =
        HttpMethod.requiresRequestBody(method)
            ? RequestBody.create(MediaType.parse("text/plain"), "")
            : null;
    return new Request.Builder()
        .url(uri.toURL())
        .method(method, body)
        .headers(Headers.of(headers))
        .build();
  }

  @Override
  public int sendRequest(Request request, String method, URI uri, Map<String, String> headers)
      throws Exception {
    Response response = getClient(uri).newCall(request).execute();
    try (ResponseBody ignored = response.body()) {
      return response.code();
    }
  }

  @Override
  public void sendRequestWithCallback(
      Request request,
      String method,
      URI uri,
      Map<String, String> headers,
      HttpClientResult httpClientResult) {
    getClient(uri)
        .newCall(request)
        .enqueue(
            new Callback() {
              @Override
              public void onFailure(Call call, IOException e) {
                httpClientResult.complete(e);
              }

              @Override
              public void onResponse(Call call, Response response) {
                try (ResponseBody ignored = response.body()) {
                  httpClientResult.complete(response.code());
                }
              }
            });
  }

  private Call.Factory getClient(URI uri) {
    if (uri.getPath().endsWith("/read-timeout")) {
      return clientWithReadTimeout;
    }
    return client;
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    optionsBuilder.markAsLowLevelInstrumentation();
    optionsBuilder.setMaxRedirects(21); // 1st send + 20 retries
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void requestWithCustomInterceptor(boolean async) throws Throwable {
    String method = "GET";
    URI uri = resolveAddress("/success");

    HttpClientResult result = new HttpClientResult(() -> testing.runWithSpan("child", () -> {}));
    OkHttpClient.Builder builder = getClientBuilder(false);
    builder.addInterceptor(new TestInterceptor("application"));
    builder.addNetworkInterceptor(new TestInterceptor("network"));
    Call.Factory testClient = createCallFactory(builder);

    testing.runWithSpan(
        "parent",
        () -> {
          try (Scope ignored = Context.current().with(CALLER_VALUE, "caller").makeCurrent()) {
            Request request = buildRequest(method, uri, emptyMap());
            Call call = testClient.newCall(request);
            if (!async) {
              Response response = call.execute();
              try (ResponseBody ignoredBody = response.body()) {
                result.complete(response.code());
              }
              return;
            }
            call.enqueue(
                new Callback() {
                  @Override
                  public void onFailure(Call call, IOException e) {
                    result.complete(e);
                  }

                  @Override
                  public void onResponse(Call call, Response response) {
                    try (ResponseBody ignored = response.body()) {
                      result.complete(response.code());
                    }
                  }
                });
          }
        });

    assertThat(result.get()).isEqualTo(200);

    testing.waitAndAssertTraces(trace -> {
      trace.hasSpansSatisfyingExactly(
          span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
          span -> span.hasName("application-before").hasParent(trace.getSpan(0)),
          span -> span.hasName("GET").hasKind(SpanKind.CLIENT).hasParent(trace.getSpan(0)),
          span ->
              span.hasName("test-http-server").hasKind(SpanKind.SERVER).hasParent(trace.getSpan(2)),
          span -> span.hasName("network-before").hasParent(trace.getSpan(0)),
          span -> span.hasName("network-after").hasParent(trace.getSpan(0)),
          span -> span.hasName("application-after").hasParent(trace.getSpan(0)),
          span -> span.hasName("child").hasKind(SpanKind.INTERNAL).hasParent(trace.getSpan(0)));
    });
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void requestBodyUsesNetworkInterceptorContext(boolean async) throws Throwable {
    AtomicInteger writes = new AtomicInteger();
    RequestBody body =
        new RequestBody() {
          @Override
          public MediaType contentType() {
            return MediaType.parse("text/plain");
          }

          @Override
          public void writeTo(BufferedSink sink) throws IOException {
            assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("network");
            testing.runWithSpan("body", () -> {});
            writes.incrementAndGet();
            sink.writeUtf8("streamed request");
          }
        };
    OkHttpClient.Builder builder = getClientBuilder(false);
    createCallFactory(builder);
    builder.addNetworkInterceptor(chain -> {
      assertThat(chain.request().body()).isSameAs(body);
      assertThat(chain.request().header("traceparent")).isNotBlank();
      try (Scope ignored = Context.root().with(CALLER_VALUE, "network").makeCurrent()) {
        Response response = chain.proceed(chain.request());
        assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("network");
        assertThat(response.request().body()).isSameAs(body);
        return response;
      }
    });
    Call.Factory testClient = createCallFactory(builder);
    Request request =
        new Request.Builder().url(resolveAddress("/success").toURL()).post(body).build();
    HttpClientResult result = new HttpClientResult(() -> {});
    testing.runWithSpan(
        "parent",
        () -> {
          Call call = testClient.newCall(request);
          if (!async) {
            Response response = call.execute();
            try (ResponseBody ignored = response.body()) {
              result.complete(response.code());
            }
          } else {
            call.enqueue(
                new Callback() {
                  @Override
                  public void onFailure(Call call, IOException e) {
                    result.complete(e);
                  }

                  @Override
                  public void onResponse(Call call, Response response) {
                    try (ResponseBody ignored = response.body()) {
                      result.complete(response.code());
                    }
                  }
                });
          }
        });
    assertThat(result.get()).isEqualTo(200);
    assertThat(writes).hasValue(1);
    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasNoParent(),
                span -> span.hasName("POST").hasKind(SpanKind.CLIENT).hasParent(trace.getSpan(0)),
                span -> span.hasName("test-http-server").hasParent(trace.getSpan(1))),
        trace -> trace.hasSpansSatisfyingExactly(span -> span.hasName("body").hasNoParent()));
  }

  @Test
  void nestedCallsHaveIndependentResendCounts() throws Throwable {
    URI uri = resolveAddress("/success");
    Request nestedRequest = buildRequest("GET", uri, emptyMap());
    // A bound, non-listening socket deterministically refuses connections without port reuse.
    try (Socket socket = new Socket()) {
      socket.bind(new InetSocketAddress("localhost", 0));
      Request failingRequest =
          new Request.Builder().url("http://localhost:" + socket.getLocalPort() + "/").build();
      OkHttpClient.Builder builder = getClientBuilder(false);
      builder.addNetworkInterceptor(chain -> {
        try (ResponseBody ignored = client.newCall(nestedRequest).execute().body()) {
          assertThat(ignored).isNotNull();
        }
        assertThatThrownBy(() -> client.newCall(failingRequest).execute())
            .isInstanceOf(IOException.class);
        return chain.proceed(chain.request());
      });
      Call.Factory testClient = createCallFactory(builder);
      testing.runWithSpan(
          "parent",
          () -> {
            try (ResponseBody ignored = testClient.newCall(nestedRequest).execute().body()) {
              assertThat(ignored).isNotNull();
            }
          });
    }
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span -> assertClientSpan(span, uri, "GET", 200, null).hasParent(trace.getSpan(0)),
            span -> span.hasName("test-http-server").hasParent(trace.getSpan(1)),
            span -> assertClientSpan(span, uri, "GET", 200, null).hasParent(trace.getSpan(0)),
            span -> span.hasName("test-http-server").hasParent(trace.getSpan(3)),
            span ->
                span.hasName("GET")
                    .hasKind(SpanKind.CLIENT)
                    .hasParent(trace.getSpan(0))
                    .hasStatusSatisfying(status -> status.hasCode(StatusCode.ERROR))));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void interceptorThreadHandoffsPreserveCallAndExchange(boolean applicationHandoff)
      throws Throwable {
    ExecutorService executor = Executors.newCachedThreadPool();
    try {
      OkHttpClient.Builder builder = getClientBuilder(false);
      builder.retryOnConnectionFailure(false);
      boolean hasHeaderCallbacks = configureHandoff(builder);
      if (applicationHandoff) {
        builder.addInterceptor(chain -> {
          assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("caller");
          return proceedOnWorker(chain, executor);
        });
      }
      builder.addNetworkInterceptor(chain -> {
        assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("caller");
        try (Scope ignored = Context.current().with(CALLER_VALUE, "network").makeCurrent()) {
          return proceedOnWorker(chain, executor);
        }
      });
      Call.Factory testClient = createCallFactory(builder);
      URI uri = resolveAddress("/redirect");
      Request request = new Request.Builder().url(uri.toURL()).build();
      testing.runWithSpan(
          "parent",
          () -> {
            try (Scope ignored = Context.current().with(CALLER_VALUE, "caller").makeCurrent()) {
              Response response = testClient.newCall(request).execute();
              try (ResponseBody ignoredBody = response.body()) {
                assertThat(response.code()).isEqualTo(200);
              }
            }
          });
      if (hasHeaderCallbacks) {
        testing.waitAndAssertTraces(trace -> {
          trace.hasSize(7);
          SpanData redirect = findClientSpan(trace, uri);
          SpanData success = findClientSpan(trace, uri.resolve("/success"));
          trace.hasSpansSatisfyingExactlyInAnyOrder(
              span -> span.hasName("parent").hasNoParent(),
              span -> assertClientSpan(span, uri, "GET", 302, null).hasParent(trace.getSpan(0)),
              span -> span.hasName("test-http-server").hasParent(redirect),
              span -> span.hasName("headers-/redirect").hasParent(redirect),
              span ->
                  assertClientSpan(span, uri.resolve("/success"), "GET", 200, 1)
                      .hasParent(trace.getSpan(0)),
              span -> span.hasName("test-http-server").hasParent(success),
              span -> span.hasName("headers-/success").hasParent(success));
        });
      } else {
        testing.waitAndAssertTraces(trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("parent").hasNoParent(),
                span -> assertClientSpan(span, uri, "GET", 302, null).hasParent(trace.getSpan(0)),
                span -> span.hasName("test-http-server").hasParent(trace.getSpan(1)),
                span ->
                    assertClientSpan(span, uri.resolve("/success"), "GET", 200, 1)
                        .hasParent(trace.getSpan(0)),
                span -> span.hasName("test-http-server").hasParent(trace.getSpan(3))));
      }
    } finally {
      executor.shutdownNow();
    }
  }

  private static SpanData findClientSpan(TraceAssert trace, URI uri) {
    List<SpanData> matches =
        IntStream.range(0, 7)
            .mapToObj(trace::getSpan)
            .filter(span -> span.getKind() == SpanKind.CLIENT)
            .filter(span -> uri.toString().equals(span.getAttributes().get(URL_FULL)))
            .collect(toList());
    assertThat(matches).hasSize(1);
    return matches.get(0);
  }

  private static Response proceedOnWorker(Interceptor.Chain chain, ExecutorService executor)
      throws IOException {
    Context context = Context.current();
    try {
      return executor
          .submit(() -> {
            try (Scope ignored = context.makeCurrent()) {
              return chain.proceed(chain.request());
            }
          })
          .get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IOException(e);
    } catch (ExecutionException e) {
      throw new IOException(e.getCause());
    }
  }

  private class TestInterceptor implements Interceptor {

    private final String name;

    private TestInterceptor(String name) {
      this.name = name;
    }

    @Override
    public Response intercept(Interceptor.Chain chain) throws IOException {
      assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("caller");
      testing.runWithSpan(name + "-before", () -> {});
      Request request = chain.request().newBuilder().build();

      Response response = chain.proceed(request);
      assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("caller");
      testing.runWithSpan(name + "-after", () -> {});
      return response;
    }
  }
}
