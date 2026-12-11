/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.spring.smoketest;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.JvmAttributes.JVM_GC_ACTION;
import static io.opentelemetry.semconv.JvmAttributes.JVM_GC_NAME;
import static io.opentelemetry.semconv.incubating.JvmIncubatingAttributes.JVM_GC_CAUSE;

import java.net.URI;
import org.assertj.core.api.AbstractIterableAssert;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledInNativeImage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.RequestEntity;
import org.springframework.web.client.RestTemplate;

@SpringBootTest(
    classes = {
      OtelSpringStarterSmokeTestApplication.class,
      AbstractOtelSpringStarterSmokeTest.TestConfiguration.class,
      SpringSmokeOtelConfiguration.class
    },
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      // The headers are simply set here to make sure that headers can be parsed
      "otel.exporter.otlp.headers.c=3",
      "otel.instrumentation.runtime-telemetry.emit-experimental-metrics=true",
      "otel.instrumentation.runtime-telemetry.capture-gc-cause=true",
      "otel.spring-starter.capture-thread-attributes=true",
    })
class OtelSpringStarterSmokeTest extends AbstractOtelSpringStarterSmokeTest {

  @Autowired protected TestRestTemplate testRestTemplate;
  @Autowired private RestTemplateBuilder restTemplateBuilder;

  @Test
  @DisabledInNativeImage // Native Image does not support JMX GC notifications.
  void capturesGcCauseWhenEnabled() {
    System.gc();

    testing.waitAndAssertMetrics(
        "io.opentelemetry.runtime-telemetry",
        metric ->
            metric
                .hasName("jvm.gc.duration")
                .hasHistogramPointsSatisfying(point ->
                    point.hasAttributesSatisfyingExactly(
                        satisfies(JVM_GC_NAME, val -> val.isNotBlank()),
                        satisfies(JVM_GC_ACTION, val -> val.isNotBlank()),
                        satisfies(JVM_GC_CAUSE, val -> val.isNotBlank()))));
  }

  @Override
  void makeClientCall() {
    HttpHeaders headers = new HttpHeaders();
    headers.add("key", "value");

    testRestTemplate.exchange(
        new RequestEntity<>(
            null, headers, HttpMethod.GET, URI.create(OtelSpringStarterSmokeTestController.PING)),
        String.class);
  }

  @Override
  void httpClientCall(String path) {
    RestTemplate restTemplate = restTemplateBuilder.rootUri("http://localhost:" + port).build();
    restTemplate.getForObject(path, String.class);
  }

  @Override
  protected void assertAdditionalMetrics() {
    testing.waitAndAssertMetrics(
        "io.opentelemetry.micrometer-1.5", "disk.total", AbstractIterableAssert::isNotEmpty);
  }
}
