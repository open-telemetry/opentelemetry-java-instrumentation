/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.autoconfigure.internal.properties;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.incubator.config.DeclarativeConfigProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

class EarlyInstrumentationConfigTest {

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void readsBeforeApplicationContextExists(boolean declarative) {
    MockEnvironment environment = new MockEnvironment();
    if (declarative) {
      environment
          .withProperty("otel.file_format", "1.1")
          .withProperty(
              "otel.instrumentation/development.java.logback_appender.capture_code_attributes/development",
              "false")
          .withProperty(
              "otel.instrumentation/development.java.logback_appender.experimental_log_attributes/development",
              "true")
          .withProperty(
              "otel.instrumentation/development.java.common.logging.trace_id_key", "trace");
    } else {
      environment
          .withProperty(
              "otel.instrumentation.logback-appender.experimental.capture-code-attributes", "false")
          .withProperty(
              "otel.instrumentation.logback-appender.experimental-log-attributes", "true")
          .withProperty("otel.instrumentation.common.logging.trace-id-key", "trace");
    }

    DeclarativeConfigProperties config = EarlyInstrumentationConfig.create(environment).get("java");
    DeclarativeConfigProperties appender = config.get("logback_appender");
    assertThat(appender.getBoolean("capture_code_attributes/development")).isFalse();
    assertThat(appender.getBoolean("experimental_log_attributes/development")).isTrue();
    assertThat(appender.getBoolean("capture_arguments/development")).isNull();
    assertThat(config.get("common").get("logging").getString("trace_id_key")).isEqualTo("trace");
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void readsIndexedAndCommaSeparatedLists(boolean declarative) {
    MockEnvironment environment = new MockEnvironment();
    String prefix;
    if (declarative) {
      environment.withProperty("otel.file_format", "1.1");
      prefix =
          "otel.instrumentation/development.java.logback_appender.mdc_attributes/development.";
    } else {
      prefix = "otel.instrumentation.logback-appender.experimental.mdc-attributes.";
    }
    environment
        .withProperty(prefix + "included[0]", " key* ")
        .withProperty(prefix + "included[1]", " ")
        .withProperty(prefix + "included[2]", "other")
        .withProperty(prefix + "excluded", " secret, ,password ");

    DeclarativeConfigProperties selector =
        EarlyInstrumentationConfig.create(environment)
            .get("java")
            .get("logback_appender")
            .get("mdc_attributes/development");
    assertThat(selector.getScalarList("included", String.class)).containsExactly("key*", "other");
    assertThat(selector.getScalarList("excluded", String.class))
        .containsExactly("secret", "password");
  }

  @Test
  void declarativeConfigurationDoesNotFallBackToFlatProperties() {
    MockEnvironment environment =
        new MockEnvironment()
            .withProperty("otel.file_format", "1.1")
            .withProperty("otel.instrumentation.logback-mdc.add-baggage", "true");

    assertThat(
            EarlyInstrumentationConfig.create(environment)
                .get("java")
                .get("logback_mdc")
                .getBoolean("add_baggage"))
        .isNull();
  }
}
