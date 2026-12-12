/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.spring.smoketest;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.ServiceAttributes.SERVICE_INSTANCE_ID;
import static io.opentelemetry.semconv.ServiceAttributes.SERVICE_NAME;
import static io.opentelemetry.semconv.TelemetryAttributes.TELEMETRY_DISTRO_NAME;
import static io.opentelemetry.semconv.TelemetryAttributes.TELEMETRY_DISTRO_VERSION;
import static io.opentelemetry.semconv.UrlAttributes.URL_PATH;
import static io.opentelemetry.semconv.incubating.ThreadIncubatingAttributes.THREAD_ID;
import static io.opentelemetry.semconv.incubating.ThreadIncubatingAttributes.THREAD_NAME;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.incubator.config.ConfigProvider;
import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import org.assertj.core.api.AbstractCharSequenceAssert;
import org.assertj.core.api.AbstractIterableAssert;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.client.RestTemplate;

@SpringBootTest(
    classes = {OtelSpringStarterSmokeTestApplication.class, SpringSmokeOtelConfiguration.class},
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnableAutoConfiguration(exclude = {MongoAutoConfiguration.class, MongoDataAutoConfiguration.class})
@ActiveProfiles("declarative")
class DeclarativeConfigSpringStarterSmokeTest extends AbstractSpringStarterSmokeTest {

  @Autowired private RestTemplateBuilder restTemplateBuilder;
  @Autowired private ConfigProvider configProvider;

  @Value("${local.server.port}")
  private int port;

  @Test
  void debugLogsSpans(CapturedOutput output) {
    // The declarative fixture has no console exporter. The debug setting installs it at startup.
    openTelemetry
        .getTracer("debug-smoke-test")
        .spanBuilder("declarative-debug-span")
        .startSpan()
        .end();
    assertThat(output.getAll()).containsOnlyOnce("declarative-debug-span");
  }

  @Test
  void configProviderReflectsDeclarativeConfig() {
    DeclarativeConfigProperties httpClientConfig =
        configProvider
            .getInstrumentationConfig()
            .getStructured("java")
            .getStructured("common")
            .getStructured("http")
            .getStructured("client");
    assertThat(httpClientConfig.getBoolean("emit_experimental_telemetry")).isTrue();
    assertThat(
            configProvider
                .getInstrumentationConfig()
                .getStructured("java")
                .getStructured("common")
                .getStructured("http")
                .getStructured("server")
                .getBoolean("emit_experimental_telemetry"))
        .isTrue();
  }

  @Test
  void experimentalRuntimeMetrics() {
    ((OpenTelemetrySdk) openTelemetry).getSdkMeterProvider().forceFlush().join(10, SECONDS);
    testing.waitAndAssertMetrics(
        "io.opentelemetry.runtime-telemetry",
        "jvm.memory.init",
        AbstractIterableAssert::isNotEmpty);
  }

  @Test
  void experimentalLogAttributes() {
    testing.clearAllExportedData();

    LoggerFactory.getLogger(DeclarativeConfigSpringStarterSmokeTest.class)
        .info("declarative-logback-attribute-smoke-test");

    assertThat(testing.getExportedLogRecords())
        .anySatisfy(log -> {
          assertThat(log.getBodyValue().asString())
              .isEqualTo("declarative-logback-attribute-smoke-test");
          assertThat(log.getAttributes().get(THREAD_NAME))
              .isEqualTo(Thread.currentThread().getName());
        });
  }

  @Test
  void ruleBasedSampler() {
    testing.clearAllExportedData();

    openTelemetry
        .getTracer("sampler-smoke-test")
        .spanBuilder("matching span")
        .setAttribute(URL_PATH, "/actuator/health")
        .startSpan()
        .end();
    assertThat(testing.getExportedSpans()).isEmpty();

    openTelemetry
        .getTracer("sampler-smoke-test")
        .spanBuilder("fallback span")
        .setAttribute(URL_PATH, "/greeting")
        .startSpan()
        .end();
    assertThat(testing.getExportedSpans())
        .singleElement()
        .satisfies(span -> assertThat(span.getAttributes().get(URL_PATH)).isEqualTo("/greeting"));
  }

  @Test
  void restTemplate() {
    testing.clearAllExportedData();

    RestTemplate restTemplate = restTemplateBuilder.rootUri("http://localhost:" + port).build();
    restTemplate.getForObject(OtelSpringStarterSmokeTestController.PING, String.class);
    testing.waitAndAssertTraces(traceAssert ->
        traceAssert.hasSpansSatisfyingExactly(
            span ->
                HttpSpanDataAssert.create(span)
                    .assertClientGetRequest("/ping")
                    .hasResourceSatisfying(
                        r -> r.hasAttribute(SERVICE_NAME, "declarative-config-spring-boot-2")),
            span ->
                HttpSpanDataAssert.create(span)
                    .assertServerGetRequest("/ping")
                    .hasResourceSatisfying(r ->
                        r.hasAttribute(TELEMETRY_DISTRO_NAME, "opentelemetry-spring-boot-starter")
                            .hasAttribute(
                                satisfies(
                                    TELEMETRY_DISTRO_VERSION,
                                    AbstractCharSequenceAssert::isNotBlank))
                            .hasAttribute(
                                satisfies(
                                    SERVICE_INSTANCE_ID, AbstractCharSequenceAssert::isNotBlank)))
                    .hasAttribute(satisfies(THREAD_ID, val -> val.isNotZero()))
                    .hasAttribute(satisfies(THREAD_NAME, val -> val.isNotBlank())),
            AbstractSpringStarterSmokeTest::withSpanAssert));
  }
}
