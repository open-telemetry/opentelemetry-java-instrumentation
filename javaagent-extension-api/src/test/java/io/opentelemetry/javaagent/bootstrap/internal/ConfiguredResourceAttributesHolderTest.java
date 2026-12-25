/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.internal;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Answers.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.config.DeclarativeConfigProperties;
import io.opentelemetry.api.incubator.ExtendedOpenTelemetry;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

class ConfiguredResourceAttributesHolderTest {

  @Test
  void resourceAttributesAreUnmodifiableAndReflectInitialization() {
    Map<String, String> view = ConfiguredResourceAttributesHolder.getResourceAttributes();
    ExtendedOpenTelemetry openTelemetry = mock(ExtendedOpenTelemetry.class);
    DeclarativeConfigProperties config =
        mock(DeclarativeConfigProperties.class, RETURNS_DEEP_STUBS);
    when(openTelemetry.getInstrumentationConfig("common")).thenReturn(config);
    when(config.get("mdc").getScalarList("resource_attributes", String.class, emptyList()))
        .thenReturn(singletonList("service.name"));

    try (MockedStatic<GlobalOpenTelemetry> global = mockStatic(GlobalOpenTelemetry.class)) {
      global.when(GlobalOpenTelemetry::get).thenReturn(openTelemetry);
      ConfiguredResourceAttributesHolder.initialize(
          Attributes.of(stringKey("service.name"), "test-service"));
    }

    assertThat(view).containsEntry("service.name", "test-service");
    assertThatThrownBy(() -> view.put("service.name", "other"))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(view::clear).isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> view.keySet().remove("service.name"))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> view.entrySet().iterator().next().setValue("other"))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThat(ConfiguredResourceAttributesHolder.getAttributeValue("service.name"))
        .isEqualTo("test-service");
  }
}
