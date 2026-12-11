/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.okhttp.v2_2;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.squareup.okhttp.Callback;
import com.squareup.okhttp.Interceptor;
import com.squareup.okhttp.MediaType;
import com.squareup.okhttp.OkHttpClient;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.RequestBody;
import com.squareup.okhttp.Response;
import com.squareup.okhttp.ResponseBody;
import com.squareup.okhttp.internal.http.HttpMethod;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientResult;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import okio.BufferedSink;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OkHttp2Test extends AbstractHttpClientTest<Request> {

  private static final ContextKey<String> CALLER_VALUE = ContextKey.named("caller-value");
  private static final ContextKey<String> OTHER_VALUE = ContextKey.named("other-value");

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
    Interceptor application = new TestInterceptor("application");
    Interceptor network = new TestInterceptor("network");
    testClient.interceptors().add(application);
    testClient.networkInterceptors().add(network);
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
    Context callerContext = Context.root().with(CALLER_VALUE, "caller");
    try (Scope ignored = callerContext.makeCurrent()) {
      assertThat(execute(testClient, request, async)).isEqualTo(200);
      assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("caller");
    }
    assertThat(continuationValue.get()).isEqualTo("continuation");
    assertThat(testClient.interceptors()).contains(application);
    assertThat(testClient.networkInterceptors().get(0)).isSameAs(network);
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

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void requestBodyUsesNetworkInterceptorContext(boolean async) throws Throwable {
    OkHttpClient testClient = new OkHttpClient();
    testClient
        .networkInterceptors()
        .add(chain -> {
          try (Scope ignored = Context.current().with(CALLER_VALUE, "body").makeCurrent()) {
            return chain.proceed(chain.request());
          }
        });
    AtomicReference<Context> bodyContext = new AtomicReference<>();
    RequestBody body =
        new RequestBody() {
          @Override
          public MediaType contentType() {
            return MediaType.parse("text/plain");
          }

          @Override
          public void writeTo(BufferedSink sink) throws IOException {
            bodyContext.set(Context.current());
            sink.writeUtf8("request body");
          }
        };
    Request request =
        new Request.Builder().url(resolveAddress("/success").toURL()).post(body).build();
    SpanContext callerSpan =
        testing.runWithSpan(
            "caller",
            () -> {
              Context callerContext =
                  Context.current().with(CALLER_VALUE, "caller").with(OTHER_VALUE, "preserved");
              try (Scope ignored = callerContext.makeCurrent()) {
                assertThat(execute(testClient, request, async)).isEqualTo(200);
                assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("caller");
                return Span.current().getSpanContext();
              }
            });
    assertThat(bodyContext.get().get(CALLER_VALUE)).isEqualTo("body");
    assertThat(bodyContext.get().get(OTHER_VALUE)).isEqualTo("preserved");
    assertThat(Span.fromContext(bodyContext.get()).getSpanContext()).isEqualTo(callerSpan);
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("caller").hasNoParent(),
            span -> span.hasName("POST").hasKind(SpanKind.CLIENT).hasParent(trace.getSpan(0)),
            span -> span.hasName("test-http-server").hasParent(trace.getSpan(1))));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void childLoadedRequestBodyUsesNetworkInterceptorContext(boolean async) throws Throwable {
    OkHttpClient testClient = new OkHttpClient();
    testClient
        .networkInterceptors()
        .add(chain -> {
          try (Scope ignored = Context.current().with(CALLER_VALUE, "body").makeCurrent()) {
            return chain.proceed(chain.request());
          }
        });
    String bodyClassName =
        "io.opentelemetry.javaagent.instrumentation.okhttp.v2_2.ChildLoadedRequestBody";
    URL testClasses = OkHttp2Test.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader childLoader =
        new URLClassLoader(new URL[] {testClasses}, OkHttp2Test.class.getClassLoader()) {
          @Override
          protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.equals(bodyClassName)) {
              return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
              Class<?> loaded = findLoadedClass(name);
              if (loaded == null) {
                loaded = findClass(name);
              }
              if (resolve) {
                resolveClass(loaded);
              }
              return loaded;
            }
          }
        }) {
      AtomicReference<Context> bodyContext = new AtomicReference<>();
      RequestBody body =
          (RequestBody)
              childLoader
                  .loadClass(bodyClassName)
                  .getConstructor(AtomicReference.class)
                  .newInstance(bodyContext);
      assertThat(body.getClass().getClassLoader()).isSameAs(childLoader);
      assertThat(RequestBody.class.getClassLoader()).isNotSameAs(childLoader);
      Request request =
          new Request.Builder().url(resolveAddress("/success").toURL()).post(body).build();
      SpanContext callerSpan =
          testing.runWithSpan(
              "caller",
              () -> {
                try (Scope ignored = Context.current().with(CALLER_VALUE, "caller").makeCurrent()) {
                  assertThat(execute(testClient, request, async)).isEqualTo(200);
                  return Span.current().getSpanContext();
                }
              });
      assertThat(bodyContext.get().get(CALLER_VALUE)).isEqualTo("body");
      assertThat(Span.fromContext(bodyContext.get()).getSpanContext()).isEqualTo(callerSpan);
      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              span -> span.hasName("caller").hasNoParent(),
              span -> span.hasName("POST").hasKind(SpanKind.CLIENT).hasParent(trace.getSpan(0)),
              span -> span.hasName("test-http-server").hasParent(trace.getSpan(1))));
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void interceptorFailureEndsSpan(boolean async) throws Exception {
    OkHttpClient testClient = new OkHttpClient();
    testClient.setRetryOnConnectionFailure(false);
    testClient
        .networkInterceptors()
        .add(chain -> {
          assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("caller");
          throw new IOException("interceptor failure");
        });
    Request request = new Request.Builder().url(resolveAddress("/success").toURL()).build();
    try (Scope ignored = Context.root().with(CALLER_VALUE, "caller").makeCurrent()) {
      assertThatThrownBy(() -> execute(testClient, request, async))
          .isInstanceOf(IOException.class)
          .hasMessage("interceptor failure");
      assertThat(Context.current().get(CALLER_VALUE)).isEqualTo("caller");
    }
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("GET")
                .hasKind(SpanKind.CLIENT)
                .hasNoParent()
                .hasStatus(StatusData.error())));
  }

  private static int execute(OkHttpClient client, Request request, boolean async) throws Throwable {
    HttpClientResult result = new HttpClientResult(() -> {});
    if (async) {
      client
          .newCall(request)
          .enqueue(
              new Callback() {
                @Override
                public void onFailure(Request req, IOException e) {
                  result.complete(e);
                }

                @Override
                public void onResponse(Response response) throws IOException {
                  try (ResponseBody ignored = response.body()) {
                    result.complete(response.code());
                  }
                }
              });
    } else {
      Response response = client.newCall(request).execute();
      try (ResponseBody ignored = response.body()) {
        result.complete(response.code());
      }
    }
    return result.get();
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
