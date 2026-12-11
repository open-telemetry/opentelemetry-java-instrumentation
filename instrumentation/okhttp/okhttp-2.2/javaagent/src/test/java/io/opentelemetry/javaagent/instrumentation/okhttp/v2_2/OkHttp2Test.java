/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.okhttp.v2_2;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import com.squareup.okhttp.Callback;
import com.squareup.okhttp.Interceptor;
import com.squareup.okhttp.MediaType;
import com.squareup.okhttp.OkHttpClient;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.RequestBody;
import com.squareup.okhttp.Response;
import com.squareup.okhttp.ResponseBody;
import com.squareup.okhttp.internal.http.HttpMethod;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientResult;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import java.io.IOException;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OkHttp2Test extends AbstractHttpClientTest<Request> {

  private static final ContextKey<String> CALLER_VALUE = ContextKey.named("caller-value");

  @RegisterExtension
  static final InstrumentationExtension testing = HttpClientInstrumentationExtension.forAgent();

  private static final OkHttpClient client = new OkHttpClient();
  private static final OkHttpClient clientWithReadTimeout = new OkHttpClient();

  @BeforeAll
  void setup() {
    client.setConnectTimeout(CONNECTION_TIMEOUT.toMillis(), MILLISECONDS);
    clientWithReadTimeout.setConnectTimeout(CONNECTION_TIMEOUT.toMillis(), MILLISECONDS);
    clientWithReadTimeout.setReadTimeout(READ_TIMEOUT.toMillis(), MILLISECONDS);
  }

  @Override
  public Request buildRequest(String method, URI uri, Map<String, String> headers)
      throws Exception {
    RequestBody body =
        HttpMethod.requiresRequestBody(method)
            ? RequestBody.create(MediaType.parse("text/plain"), "")
            : null;
    Request.Builder request = new Request.Builder().url(uri.toURL()).method(method, body);
    headers.forEach(request::header);
    return request.build();
  }

  @Override
  public int sendRequest(Request request, String method, URI uri, Map<String, String> headers)
      throws Exception {
    return getClient(uri).newCall(request).execute().code();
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
              public void onFailure(Request req, IOException e) {
                httpClientResult.complete(e);
              }

              @Override
              public void onResponse(Response response) {
                httpClientResult.complete(response.code());
              }
            });
  }

  private static OkHttpClient getClient(URI uri) {
    if (uri.getPath().endsWith("/read-timeout")) {
      return clientWithReadTimeout;
    }
    return client;
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    optionsBuilder.disableTestCircularRedirects();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void interceptorsUseCallerContext(boolean async) throws Throwable {
    OkHttpClient testClient = new OkHttpClient();
    testClient.interceptors().add(new TestInterceptor("application"));
    testClient.networkInterceptors().add(new TestInterceptor("network"));
    Request request = new Request.Builder().url(resolveAddress("/success").toURL()).build();
    Context continuationContext = Context.root().with(CALLER_VALUE, "continuation");
    testClient
        .networkInterceptors()
        .add(chain -> {
          try (Scope ignored = continuationContext.makeCurrent()) {
            return chain.proceed(chain.request());
          }
        });
    OkHttpClient nestedClient = new OkHttpClient();
    AtomicReference<String> continuationValue = new AtomicReference<>();
    testClient
        .networkInterceptors()
        .add(chain -> {
          continuationValue.set(Context.current().get(CALLER_VALUE));
          Response nested = nestedClient.newCall(request).execute();
          try (ResponseBody ignored = nested.body()) {
            assertThat(nested.code()).isEqualTo(200);
          }
          return chain.proceed(chain.request());
        });
    HttpClientResult result = new HttpClientResult(() -> {});
    Context callerContext = Context.root().with(CALLER_VALUE, "caller");
    try (Scope ignored = callerContext.makeCurrent()) {
      if (async) {
        testClient
            .newCall(request)
            .enqueue(
                new Callback() {
                  @Override
                  public void onFailure(Request req, IOException e) {
                    result.complete(e);
                  }

                  @Override
                  public void onResponse(Response response) throws IOException {
                    try (ResponseBody ignoredBody = response.body()) {
                      result.complete(response.code());
                    }
                  }
                });
      } else {
        Response response = testClient.newCall(request).execute();
        try (ResponseBody ignoredBody = response.body()) {
          result.complete(response.code());
        }
      }
      assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("caller");
    }
    assertThat(result.get()).isEqualTo(200);
    assertThat(continuationValue.get()).isEqualTo("continuation");
    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("GET").hasKind(SpanKind.CLIENT).hasNoParent(),
                span -> span.hasName("test-http-server").hasParent(trace.getSpan(0))),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("application-before").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("network-before").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("GET").hasKind(SpanKind.CLIENT).hasNoParent(),
                span -> span.hasName("test-http-server").hasParent(trace.getSpan(0))),
        trace ->
            trace.hasSpansSatisfyingExactly(span -> span.hasName("network-after").hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(
                span -> span.hasName("application-after").hasNoParent()));
  }

  private static final class TestInterceptor implements Interceptor {
    private final String name;

    private TestInterceptor(String name) {
      this.name = name;
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
      assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("caller");
      testing.runWithSpan(name + "-before", () -> {});
      Response response = chain.proceed(chain.request().newBuilder().build());
      assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("caller");
      testing.runWithSpan(name + "-after", () -> {});
      return response;
    }
  }
}
