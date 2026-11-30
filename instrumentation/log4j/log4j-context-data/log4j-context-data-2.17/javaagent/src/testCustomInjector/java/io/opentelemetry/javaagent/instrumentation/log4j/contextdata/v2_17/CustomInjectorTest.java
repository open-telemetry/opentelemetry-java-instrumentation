/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonMap;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.log4j.contextdata.ListAppender;
import io.opentelemetry.instrumentation.log4j.contextdata.Log4j2Test;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.List;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.ThreadContext;
import org.apache.logging.log4j.core.ContextDataInjector;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.util.ReadOnlyStringMap;
import org.apache.logging.log4j.util.SortedArrayStringMap;
import org.apache.logging.log4j.util.StringMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class CustomInjectorTest extends Log4j2Test {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Override
  protected InstrumentationExtension getInstrumentationExtension() {
    return testing;
  }

  @Test
  void enrichesCustomInjectorWithoutModifyingItsMap() {
    Span span =
        testing.runWithSpan(
            "test",
            () -> {
              LogManager.getLogger("TestLogger").info("custom injector");
              return Span.current();
            });

    assertThat(ListAppender.get().getEvents())
        .satisfiesExactly(event -> {
          assertThat(event.getContextData())
              .containsEntry("custom", "value")
              .containsEntry("trace_id", span.getSpanContext().getTraceId())
              .containsEntry("span_id", span.getSpanContext().getSpanId());
        });
    assertThat(ContextDataInjectorBase.lastContextData.toMap())
        .containsExactlyEntriesOf(singletonMap("custom", "value"));
  }

  @Test
  void leavesNonInjectorMapUnchanged() {
    StringMap contextData =
        testing.runWithSpan(
            "test",
            () ->
                new ContextDataInjectorBase()
                    .injectContextData(emptyList(), new SortedArrayStringMap()));
    assertThat(contextData.toMap()).containsExactlyEntriesOf(singletonMap("custom", "value"));
  }

  public static class CustomContextDataInjector implements ContextDataInjector {
    private final ContextDataInjectorBase delegate = new ContextDataInjectorBase();

    @Override
    public StringMap injectContextData(List<Property> properties, StringMap reusable) {
      return delegate.injectContextData(properties, reusable);
    }

    @Override
    public ReadOnlyStringMap rawContextData() {
      return delegate.rawContextData();
    }
  }

  public static class InheritedContextDataInjector extends ContextDataInjectorBase
      implements ContextDataInjector {}

  public static class ContextDataInjectorBase {
    private static StringMap lastContextData;

    public StringMap injectContextData(List<Property> properties, StringMap reusable) {
      StringMap contextData = new SortedArrayStringMap();
      ThreadContext.getImmutableContext().forEach(contextData::putValue);
      contextData.putValue("custom", "value");
      lastContextData = contextData;
      return contextData;
    }

    public ReadOnlyStringMap rawContextData() {
      StringMap contextData = new SortedArrayStringMap();
      ThreadContext.getImmutableContext().forEach(contextData::putValue);
      return contextData;
    }
  }
}
