/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2;

import static java.nio.charset.StandardCharsets.UTF_8;

import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.io.ByteArrayInputStream;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.http.ExecutableHttpRequest;
import software.amazon.awssdk.http.HttpExecuteRequest;
import software.amazon.awssdk.http.HttpExecuteResponse;
import software.amazon.awssdk.http.SdkHttpClient;
import software.amazon.awssdk.http.SdkHttpResponse;

public abstract class AbstractAwsSdkTest {
  protected static final boolean EXPERIMENTAL_ATTRIBUTES =
      Boolean.getBoolean("otel.instrumentation.aws-sdk.experimental-span-attributes");

  protected abstract InstrumentationExtension getTesting();

  protected boolean captureExperimentalSpanAttributes() {
    return getTesting() instanceof AgentInstrumentationExtension
        ? EXPERIMENTAL_ATTRIBUTES
        : Boolean.getBoolean("test.captureExperimentalSpanAttributes");
  }

  protected final String experimental(String value) {
    return captureExperimentalSpanAttributes() ? value : null;
  }

  protected static SdkHttpClient successfulJsonHttpClient(String body) {
    return new SdkHttpClient() {
      @Override
      public ExecutableHttpRequest prepareRequest(HttpExecuteRequest request) {
        return new ExecutableHttpRequest() {
          @Override
          public HttpExecuteResponse call() {
            return HttpExecuteResponse.builder()
                .response(
                    SdkHttpResponse.builder()
                        .statusCode(200)
                        .putHeader("Content-Type", "application/json")
                        .build())
                .responseBody(
                    AbortableInputStream.create(new ByteArrayInputStream(body.getBytes(UTF_8))))
                .build();
          }

          @Override
          public void abort() {}
        };
      }

      @Override
      public void close() {}
    };
  }
}
