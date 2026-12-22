/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.httpurlconnection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.net.HttpURLConnection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class HttpUrlHttpAttributesGetterTest {

  private final HttpUrlHttpAttributesGetter getter = new HttpUrlHttpAttributesGetter();

  @ParameterizedTest
  @NullSource
  @ValueSource(ints = {-1, 0})
  void doesNotAcquireResponseHeadersWithoutResponse(Integer statusCode) {
    HttpURLConnection connection = mock(HttpURLConnection.class);

    assertThat(getter.getHttpResponseHeader(connection, statusCode, "test-header")).isEmpty();
    verifyNoInteractions(connection);
  }

  @ParameterizedTest
  @ValueSource(ints = {200, 404, 500})
  void capturesHeadersFromReceivedResponse(int statusCode) {
    HttpURLConnection connection = mock(HttpURLConnection.class);
    when(connection.getHeaderField("test-header")).thenReturn("test-value");

    assertThat(getter.getHttpResponseHeader(connection, statusCode, "test-header"))
        .containsExactly("test-value");
  }

  @Test
  void omitsMissingResponseHeader() {
    HttpURLConnection connection = mock(HttpURLConnection.class);

    assertThat(getter.getHttpResponseHeader(connection, 200, "test-header")).isEmpty();
  }
}
