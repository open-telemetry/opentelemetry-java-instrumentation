/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.spring.smoketest;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_REQUEST_METHOD;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_ROUTE;
import static io.opentelemetry.semconv.UrlAttributes.URL_FULL;
import static io.opentelemetry.semconv.incubating.HttpIncubatingAttributes.HTTP_RESPONSE_BODY_SIZE;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.sdk.testing.assertj.ResourceAssert;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import java.util.function.Consumer;
import org.assertj.core.api.AbstractLongAssert;

public class HttpSpanDataAssert {

  private final SpanDataAssert span;

  public static HttpSpanDataAssert create(SpanDataAssert serverSpan) {
    return new HttpSpanDataAssert(serverSpan);
  }

  private HttpSpanDataAssert(SpanDataAssert span) {
    this.span = span;
  }

  @CanIgnoreReturnValue
  public HttpSpanDataAssert assertClientGetRequest(String path) {
    span.hasKind(SpanKind.CLIENT)
        .hasAttributesSatisfying(
            satisfies(URL_FULL, val -> val.endsWith(path)),
            // this attribute is set by the experimental http instrumentation
            satisfies(HTTP_RESPONSE_BODY_SIZE, AbstractLongAssert::isNotNegative));
    return this;
  }

  @CanIgnoreReturnValue
  public HttpSpanDataAssert assertServerGetRequest(String route) {
    span.hasKind(SpanKind.SERVER)
        .hasAttributesSatisfying(
            equalTo(HTTP_REQUEST_METHOD, "GET"),
            equalTo(HTTP_RESPONSE_STATUS_CODE, 200L),
            equalTo(HTTP_ROUTE, route),
            // this attribute is set by the experimental http instrumentation
            satisfies(HTTP_RESPONSE_BODY_SIZE, AbstractLongAssert::isNotNegative));
    return this;
  }

  public SpanDataAssert hasResourceSatisfying(Consumer<ResourceAssert> resource) {
    return span.hasResourceSatisfying(resource);
  }
}
