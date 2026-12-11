/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0;

import static java.util.Collections.emptyMap;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientResult;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

public abstract class AbstractOkHttp3Test extends AbstractHttpClientTest<Request> {

  private static final ContextKey<String> CALLER_VALUE = ContextKey.named("caller-value");

  protected final Call.Factory client = createCallFactory(getClientBuilder(false));
  private final Call.Factory clientWithReadTimeout = createCallFactory(getClientBuilder(true));

  protected abstract Call.Factory createCallFactory(OkHttpClient.Builder clientBuilder);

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

  @Test
  void networkInterceptorKeepsPropagationWhenScopingContinuation() throws Throwable {
    AtomicReference<String> traceparent = new AtomicReference<>();
    OkHttpClient.Builder builder = getClientBuilder(false);
    builder.addNetworkInterceptor(chain -> {
      traceparent.set(chain.request().header("traceparent"));
      try (Scope ignored = Context.root().makeCurrent()) {
        return chain.proceed(chain.request());
      }
    });
    Call.Factory testClient = createCallFactory(builder);
    Request request = buildRequest("GET", resolveAddress("/success"), emptyMap());

    testing.runWithSpan(
        "parent",
        () -> {
          Response response = testClient.newCall(request).execute();
          try (ResponseBody ignored = response.body()) {
            assertThat(response.code()).isEqualTo(200);
          }
        });

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasNoParent(),
            span -> span.hasName("GET").hasKind(SpanKind.CLIENT).hasParent(trace.getSpan(0)),
            span -> span.hasName("test-http-server").hasParent(trace.getSpan(1))));
    assertThat(traceparent.get()).isNotBlank();
  }

  private class TestInterceptor implements Interceptor {

    private final String name;

    private TestInterceptor(String name) {
      this.name = name;
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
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
