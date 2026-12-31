/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class GenAiAgentSpanNameExtractorTest {

  @Mock(answer = Answers.CALLS_REAL_METHODS)
  GenAiAgentAttributesGetter<Request, Void> getter;

  @ParameterizedTest
  @MethodSource("spanNameParams")
  void shouldExtractSpanName(
      @Nullable String operationName, @Nullable String agentName, String expectedSpanName) {
    Request request = new Request();
    if (operationName != null) {
      when(getter.getOperationName(request)).thenReturn(operationName);
    }
    when(getter.getAgentName(request)).thenReturn(agentName);

    SpanNameExtractor<Request> underTest = GenAiAgentSpanNameExtractor.create(getter);

    assertThat(underTest.extract(request)).isEqualTo(expectedSpanName);
  }

  static Stream<Arguments> spanNameParams() {
    return Stream.of(
        Arguments.of(null, "Math Tutor", "invoke_agent Math Tutor"),
        Arguments.of(null, null, "invoke_agent"),
        Arguments.of(null, "", "invoke_agent"),
        Arguments.of("create_agent", "Math Tutor", "create_agent Math Tutor"),
        Arguments.of("create_agent", null, "create_agent"));
  }

  static class Request {}
}
