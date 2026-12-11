/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.okhttp.v3_0;

import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.AbstractHttpClientTest;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.http.HttpClientTestOptions;
import okhttp3.Call;
import okhttp3.EventListener;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import org.junit.jupiter.api.extension.RegisterExtension;

class OkHttp3Http2Test extends AbstractOkHttp3Test {

  @RegisterExtension
  static final InstrumentationExtension testing = HttpClientInstrumentationExtension.forLibrary();

  @Override
  public Call.Factory createCallFactory(OkHttpClient.Builder clientBuilder) {
    clientBuilder.protocols(singletonList(Protocol.H2_PRIOR_KNOWLEDGE));
    return OkHttpTelemetry.builder(testing.getOpenTelemetry())
        .setRequestHeaders(AbstractHttpClientTest.TEST_HEADERS)
        .setResponseHeaders(AbstractHttpClientTest.TEST_HEADERS)
        .build()
        .instrument(clientBuilder.build());
  }

  @Override
  protected void configureHandoff(OkHttpClient.Builder builder) {
    builder.eventListener(
        new EventListener() {
          @Override
          public void requestHeadersEnd(Call call, Request request) {
            assertThat(Span.current().getSpanContext().getSpanId())
                .isEqualTo(request.header("traceparent").substring(36, 52));
          }
        });
  }

  @Override
  protected void configure(HttpClientTestOptions.Builder optionsBuilder) {
    super.configure(optionsBuilder);

    // https does not work with H2_PRIOR_KNOWLEDGE
    optionsBuilder.disableTestHttps();
    optionsBuilder.setHttpProtocolVersion(uri -> "2");
  }
}
