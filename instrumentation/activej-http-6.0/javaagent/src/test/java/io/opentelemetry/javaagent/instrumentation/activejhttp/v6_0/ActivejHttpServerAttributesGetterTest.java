/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.activejhttp.v6_0;

import static org.assertj.core.api.Assertions.assertThat;

import io.activej.http.HttpRequest;
import javax.annotation.Nullable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class ActivejHttpServerAttributesGetterTest {

  @ParameterizedTest
  @CsvSource({
    "http://localhost/foo,",
    "http://localhost/foo?, ''",
    "http://localhost?, ''",
    "http://localhost/foo?search=a%2Bb, search=a%2Bb"
  })
  void extractsQuery(String url, @Nullable String expectedQuery) {
    HttpRequest request = HttpRequest.get(url).build();

    assertThat(new ActivejHttpServerAttributesGetter().getUrlQuery(request))
        .isEqualTo(expectedQuery);
  }
}
