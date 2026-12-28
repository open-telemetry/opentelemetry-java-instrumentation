/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.common.KeyValue;
import io.opentelemetry.api.common.Value;
import org.junit.jupiter.api.Test;

class SpringAiJsonValueParserTest {

  @Test
  void parsesJsonObject() {
    Value<?> parsed =
        SpringAiJsonValueParser.parseObject(
            "{\"city\":\"Paris\",\"count\":3,\"ratio\":1.5,\"active\":true,\"extra\":null,\"tags\":[\"a\",\"b\"]}");

    assertThat(parsed)
        .isEqualTo(
            Value.of(
                KeyValue.of("city", Value.of("Paris")),
                KeyValue.of("count", Value.of(3L)),
                KeyValue.of("ratio", Value.of(1.5)),
                KeyValue.of("active", Value.of(true)),
                KeyValue.of("extra", Value.empty()),
                KeyValue.of("tags", Value.of(Value.of("a"), Value.of("b")))));
  }

  @Test
  void parseObjectReturnsNullForNonObjectOrInvalidJson() {
    assertThat(SpringAiJsonValueParser.parseObject(null)).isNull();
    assertThat(SpringAiJsonValueParser.parseObject("")).isNull();
    assertThat(SpringAiJsonValueParser.parseObject("[1, 2]")).isNull();
    assertThat(SpringAiJsonValueParser.parseObject("\"hello\"")).isNull();
    assertThat(SpringAiJsonValueParser.parseObject("{invalid")).isNull();
  }

  @Test
  void parseValueOrStringFallsBackToStringForPlainText() {
    assertThat(SpringAiJsonValueParser.parseValueOrString("rainy, 57F"))
        .isEqualTo(Value.of("rainy, 57F"));
    assertThat(SpringAiJsonValueParser.parseValueOrString("42")).isEqualTo(Value.of(42L));
    assertThat(SpringAiJsonValueParser.parseValueOrString(null)).isNull();
  }
}
