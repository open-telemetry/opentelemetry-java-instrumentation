/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0;

import static java.util.Collections.singletonList;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okhttp3.internal.duplex.DuplexRequestBody;
import okio.BufferedSink;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class LegacyDuplexTest extends AbstractOkHttp3Test {
  private static final ContextKey<String> VALUE = ContextKey.named("duplex-caller");

  @RegisterExtension
  static final InstrumentationExtension testing = HttpClientInstrumentationExtension.forLibrary();

  @RegisterExtension static final DuplexTestServer duplexServer = new DuplexTestServer();

  @Override
  public Call.Factory createCallFactory(OkHttpClient.Builder builder) {
    builder.protocols(singletonList(Protocol.H2_PRIOR_KNOWLEDGE));
    return OkHttpTelemetry.builder(testing.getOpenTelemetry())
        .setRequestHeaders(AbstractHttpClientTest.TEST_HEADERS)
        .setResponseHeaders(AbstractHttpClientTest.TEST_HEADERS)
        .build()
        .instrument(builder.build());
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    super.configure(optionsBuilder);
    optionsBuilder.disableTestHttps();
    optionsBuilder.setHttpProtocolVersion(uri -> "2");
  }

  @Test
  void legacyDuplexSinkRemainsOpen() throws Exception {
    AtomicReference<BufferedSink> sink = new AtomicReference<>();
    RequestBody body = new DuplexBody(sink);
    OkHttpClient.Builder builder = new OkHttpClient.Builder();
    builder.addNetworkInterceptor(chain -> {
      try (Scope ignored = Context.current().with(VALUE, "network").makeCurrent()) {
        return chain.proceed(chain.request());
      }
    });
    Call.Factory client = createCallFactory(builder);
    Request request = new Request.Builder().url(duplexServer.url()).post(body).build();
    Response response = client.newCall(request).execute();
    try (ResponseBody ignored = response.body()) {
      assertThat(response.code()).isEqualTo(200);
      assertThat(sink.get()).isNotNull();
      sink.get().writeUtf8("after writeTo").flush();
      sink.get().close();
      assertThat(duplexServer.requestBody().get(10, SECONDS)).isEqualTo("after writeTo");
      assertThat(response.body().string()).isEmpty();
    }
  }

  private static final class DuplexBody extends RequestBody implements DuplexRequestBody {
    private final AtomicReference<BufferedSink> sink;

    private DuplexBody(AtomicReference<BufferedSink> sink) {
      this.sink = sink;
    }

    @Override
    public MediaType contentType() {
      return null;
    }

    @Override
    public void writeTo(BufferedSink sink) throws IOException {
      assertThat(Context.current().get(VALUE)).isEqualTo("network");
      this.sink.set(sink);
    }
  }
}
