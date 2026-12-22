/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.awssdk.v2_2.AwsSdkTelemetry;
import java.io.InputStream;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.http.SdkHttpResponse;

class TracingExecutionInterceptorTest {

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void doesNotReadHttpErrorBody(boolean recordIndividualHttpError) {
    ExecutionInterceptor interceptor =
        AwsSdkTelemetry.builder(OpenTelemetry.noop())
            .setRecordIndividualHttpError(recordIndividualHttpError)
            .build()
            .createExecutionInterceptor();
    ExecutionAttributes attributes = mock(ExecutionAttributes.class);
    when(attributes.getAttribute(any())).thenReturn(Context.root());
    software.amazon.awssdk.core.interceptor.Context.ModifyHttpResponse response =
        mock(software.amazon.awssdk.core.interceptor.Context.ModifyHttpResponse.class);
    when(response.httpResponse()).thenReturn(SdkHttpResponse.builder().statusCode(500).build());
    InputStream body =
        new InputStream() {
          @Override
          public int read() {
            throw new AssertionError("Telemetry must not read the response body");
          }
        };
    Optional<InputStream> responseBody = Optional.of(body);
    when(response.responseBody()).thenReturn(responseBody);

    assertThat(interceptor.modifyHttpResponseContent(response, attributes)).isSameAs(responseBody);
  }
}
