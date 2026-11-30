/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static io.opentelemetry.api.trace.SpanKind.CLIENT;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static java.util.logging.Level.FINE;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import io.opentelemetry.sdk.testing.junit5.OpenTelemetryExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Filter;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.Stream;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

class SpringAiStreamTracingTest {

  @RegisterExtension static final OpenTelemetryExtension testing = OpenTelemetryExtension.create();

  @ParameterizedTest
  @MethodSource("failureStages")
  void loggingFailurePreservesStreamAndSpanCompletion(boolean failAtSnapshot) {
    RuntimeException extractionFailure = new IllegalStateException("response extraction failed");
    AtomicBoolean failExtraction = new AtomicBoolean(!failAtSnapshot);
    Generation generation =
        new Generation(new AssistantMessage("test response")) {
          @Override
          public AssistantMessage getOutput() {
            if (failExtraction.getAndSet(false)) {
              throw extractionFailure;
            }
            return super.getOutput();
          }
        };
    ChatResponse response = new ChatResponse(List.of(generation));
    Prompt prompt = new Prompt("test prompt", ChatOptions.builder().model("test-model").build());
    SpringAiRequest request = SpringAiRequest.create(prompt, this, true);

    Logger logger = Logger.getLogger(SpringAiStreamTracing.class.getName());
    Level previousLevel = logger.getLevel();
    Filter previousFilter = logger.getFilter();
    List<LogRecord> diagnostics = new ArrayList<>();
    try {
      logger.setLevel(FINE);
      logger.setFilter(record -> {
        diagnostics.add(record);
        throw new IllegalStateException("logging backend failed");
      });

      assertThat(
              SpringAiStreamTracing.wrap(Flux.just(response), request)
                  .doOnNext(item -> {
                    if (failAtSnapshot) {
                      failExtraction.set(true);
                    }
                  })
                  .blockLast(Duration.ofSeconds(5)))
          .isSameAs(response);
    } finally {
      logger.setFilter(previousFilter);
      logger.setLevel(previousLevel);
    }

    assertThat(diagnostics)
        .satisfiesExactly(record -> {
          assertThat(record.getLevel()).isEqualTo(FINE);
          assertThat(record.getThrown()).isSameAs(extractionFailure);
        });
    assertThat(testing.getSpans())
        .satisfiesExactly(span ->
            assertThat(span)
                .hasName("chat test-model")
                .hasKind(CLIENT)
                .hasStatus(StatusData.unset()));
  }

  private static Stream<Arguments> failureStages() {
    return Stream.of(argumentSet("state update", false), argumentSet("terminal snapshot", true));
  }
}
