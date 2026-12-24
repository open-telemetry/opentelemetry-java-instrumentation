/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v1_11.internal;

import static java.util.Collections.emptyMap;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.amazonaws.services.sqs.model.SendMessageBatchRequest;
import com.amazonaws.services.sqs.model.SendMessageBatchRequestEntry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.instrumentation.awssdk.v1_11.AwsSdkTelemetry;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class SqsParentContextTest {
  @RegisterExtension
  static final InstrumentationExtension testing = LibraryInstrumentationExtension.create();

  private static final ContextKey<String> TEST_CONTEXT_KEY = ContextKey.named("test-context-key");
  private static final String TRACE_HEADER =
      "Root=1-5759e988-bd862e3fe1be46a994272793;Parent=53995c3f42cd8ad8;Sampled=1";

  @Test
  void preservesParentContextValues() {
    Context parentContext = Context.root().with(TEST_CONTEXT_KEY, "test-value");

    Context extractedContext =
        SqsParentContext.ofSystemAttributes(
            parentContext, singletonMap(SqsParentContext.AWS_TRACE_SYSTEM_ATTRIBUTE, TRACE_HEADER));

    assertThat(extractedContext.get(TEST_CONTEXT_KEY)).isEqualTo("test-value");
    assertThat(Span.fromContext(extractedContext).getSpanContext().isValid()).isTrue();
  }

  @Test
  void readsAndWritesMessageSystemAttribute() {
    assumeTrue(SqsMessageSystemAttributeAccess.isAvailable());

    SendMessageBatchRequestEntry entry = new SendMessageBatchRequestEntry("id", "body");
    SendMessageBatchRequestEntry updatedEntry =
        SqsMessageSystemAttributeAccess.withTraceHeader(entry, TRACE_HEADER);
    assertThat(updatedEntry).isNotNull();
    assertThat(SqsMessageSystemAttributeAccess.getTraceHeader(updatedEntry))
        .isEqualTo(TRACE_HEADER);
    assertThat(SqsMessageSystemAttributeAccess.withTraceHeader(updatedEntry, "replacement"))
        .isNull();
    Context creationContext =
        SqsParentContext.ofTraceHeader(
            SqsMessageSystemAttributeAccess.getTraceHeader(updatedEntry));
    assertThat(Span.fromContext(creationContext).getSpanContext().getSpanId())
        .isEqualTo("53995c3f42cd8ad8");
  }

  @Test
  void omitsTraceHeaderWhenAccessorFails() throws Exception {
    assumeTrue(SqsMessageSystemAttributeAccess.isAvailable());

    SendMessageBatchRequestEntry entry = mock(SendMessageBatchRequestEntry.class);
    Method getter = SendMessageBatchRequestEntry.class.getMethod("getMessageSystemAttributes");
    when(getter.invoke(entry)).thenThrow(new IllegalStateException("accessor failed"));

    assertThat(SqsMessageSystemAttributeAccess.getTraceHeader(entry)).isNull();
    assertThat(SqsMessageSystemAttributeAccess.withTraceHeader(entry, TRACE_HEADER)).isNull();
  }

  @Test
  void preservesOriginalRequestWhenCreationContextInjectionFails()
      throws ReflectiveOperationException {
    assumeTrue(SqsMessageSystemAttributeAccess.isAvailable());

    SendMessageBatchRequestEntry firstEntry = new SendMessageBatchRequestEntry("first", "body");
    SendMessageBatchRequestEntry failingEntry = mock(SendMessageBatchRequestEntry.class);
    Method getter = SendMessageBatchRequestEntry.class.getMethod("getMessageSystemAttributes");
    when(getter.invoke(failingEntry))
        .thenReturn(emptyMap())
        .thenThrow(new IllegalStateException("accessor failed"));
    when(failingEntry.getMessageAttributes()).thenReturn(emptyMap());
    SendMessageBatchRequest request =
        new SendMessageBatchRequest("https://example.com/queue")
            .withEntries(firstEntry, failingEntry);

    assertThat(
            AwsSdkTelemetry.create(testing.getOpenTelemetry())
                .createRequestHandler()
                .beforeMarshalling(request))
        .isSameAs(request);
    assertThat(request.getEntries()).containsExactly(firstEntry, failingEntry);
    assertThat(SqsMessageSystemAttributeAccess.getTraceHeader(firstEntry)).isNull();
  }
}
