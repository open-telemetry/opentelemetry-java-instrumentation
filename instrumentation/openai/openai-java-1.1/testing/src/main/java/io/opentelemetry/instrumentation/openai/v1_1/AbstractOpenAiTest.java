/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.openai.v1_1;

import static io.opentelemetry.instrumentation.api.internal.SemconvExceptionSignal.emitExceptionAsLogs;
import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeSchemaUrl;
import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static java.util.Collections.emptyList;
import static org.assertj.core.api.Assertions.assertThat;

import com.openai.client.OpenAIClient;
import com.openai.client.OpenAIClientAsync;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.client.okhttp.OpenAIOkHttpClientAsync;
import io.opentelemetry.api.logs.Severity;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.openai.TestHelper;
import io.opentelemetry.instrumentation.openai.v3_0.OpenAi3TestHelper;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.recording.RecordingExtension;
import io.opentelemetry.sdk.testing.assertj.LogRecordDataAssert;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.semconv.SchemaUrls;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.Parameter;
import org.junit.jupiter.params.ParameterizedClass;
import org.junit.jupiter.params.provider.EnumSource;

@ParameterizedClass
@EnumSource(AbstractOpenAiTest.TestType.class)
abstract class AbstractOpenAiTest {
  enum TestType {
    SYNC,
    SYNC_FROM_ASYNC,
    ASYNC,
    ASYNC_FROM_SYNC,
  }

  protected static final String INSTRUMENTATION_NAME = "io.opentelemetry.openai-java-1.1";
  protected static final String INFERENCE_EXCEPTION_EVENT = "gen_ai.client.inference.exception";

  private static final String API_URL = "https://api.openai.com/v1";

  @RegisterExtension static final RecordingExtension recording = new RecordingExtension(API_URL);

  protected static final TestHelper testHelper =
      testLatestDeps() ? new OpenAi3TestHelper() : new OpenAi1TestHelper();

  protected abstract InstrumentationExtension getTesting();

  protected abstract OpenAIClient wrap(OpenAIClient client);

  protected abstract OpenAIClientAsync wrap(OpenAIClientAsync client);

  private OpenAIClient rawClient;
  private OpenAIClientAsync rawClientAsync;

  protected OpenAIClient getRawClient() {
    if (rawClient == null) {
      OpenAIOkHttpClient.Builder builder =
          OpenAIOkHttpClient.builder().baseUrl("http://localhost:" + recording.getPort());
      if (recording.isRecording()) {
        builder.apiKey(System.getenv("OPENAI_API_KEY"));
      } else {
        builder.apiKey("unused");
      }
      rawClient = builder.build();
    }
    return rawClient;
  }

  protected OpenAIClientAsync getRawClientAsync() {
    if (rawClientAsync == null) {
      OpenAIOkHttpClientAsync.Builder builder =
          OpenAIOkHttpClientAsync.builder().baseUrl("http://localhost:" + recording.getPort());
      if (recording.isRecording()) {
        builder.apiKey(System.getenv("OPENAI_API_KEY"));
      } else {
        builder.apiKey("unused");
      }
      rawClientAsync = builder.build();
    }
    return rawClientAsync;
  }

  protected OpenAIClient getClient() {
    return wrap(getRawClient());
  }

  protected OpenAIClientAsync getClientAsync() {
    return wrap(getRawClientAsync());
  }

  protected abstract List<Consumer<SpanDataAssert>> maybeWithTransportSpan(
      Consumer<SpanDataAssert> span);

  /**
   * Returns the log record assertions expected when a GenAI client operation fails. Empty unless
   * exceptions are emitted as logs, in which case it contains the GenAI exception log, preceded by
   * any transport-level exception logs supplied by {@link #transportExceptionLogs}.
   */
  protected final List<Consumer<LogRecordDataAssert>> genAiClientExceptionLogs(
      Throwable thrown, String eventName) {
    if (!emitExceptionAsLogs()) {
      return emptyList();
    }
    List<Consumer<LogRecordDataAssert>> logs = new ArrayList<>(transportExceptionLogs());
    logs.add(logRecord ->
        logRecord
            .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_37_0))
            .hasSeverity(Severity.WARN)
            .hasEventName(eventName)
            .hasException(thrown)
            .hasTotalAttributeCount(3));
    return logs;
  }

  /**
   * Returns the transport-level exception log assertions emitted by additional instrumentation
   * (e.g. the HTTP client under the javaagent), ordered before the GenAI exception log. Empty by
   * default.
   */
  protected List<Consumer<LogRecordDataAssert>> transportExceptionLogs() {
    return emptyList();
  }

  /**
   * Runs {@code sync} or {@code async} against the client the current {@link TestType} uses. The
   * async result must complete outside the client span's context.
   */
  protected <T> T call(
      Function<OpenAIClient, T> sync, Function<OpenAIClientAsync, CompletableFuture<T>> async) {
    switch (testType) {
      case SYNC:
        return sync.apply(getClient());
      case SYNC_FROM_ASYNC:
        return sync.apply(getClientAsync().sync());
      case ASYNC:
      case ASYNC_FROM_SYNC:
        OpenAIClientAsync client =
            testType == TestType.ASYNC ? getClientAsync() : getClient().async();
        return async
            .apply(client)
            .thenApply(res -> {
              assertThat(Span.fromContextOrNull(Context.current())).isNull();
              return res;
            })
            .join();
    }
    throw new AssertionError();
  }

  @Parameter protected TestType testType;
}
