/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static net.bytebuddy.matcher.ElementMatchers.is;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.List;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.logging.log4j.core.ContextDataInjector;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.impl.MutableLogEvent;
import org.apache.logging.log4j.core.impl.ThreadContextDataInjector.ForCopyOnWriteThreadContextMap;
import org.apache.logging.log4j.core.impl.ThreadContextDataInjector.ForDefaultThreadContextMap;
import org.apache.logging.log4j.core.impl.ThreadContextDataInjector.ForGarbageFreeThreadContextMap;
import org.apache.logging.log4j.util.ReadOnlyStringMap;
import org.apache.logging.log4j.util.SortedArrayStringMap;
import org.apache.logging.log4j.util.StringMap;

class LogEventContextDataInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return namedOneOf(
        "org.apache.logging.log4j.core.impl.Log4jLogEvent",
        "org.apache.logging.log4j.core.impl.ReusableLogEventFactory",
        "org.apache.logging.log4j.core.impl.ThreadContextDataInjector");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("getServiceProviders").and(takesArguments(0)),
        getClass().getName() + "$ServiceProviderDiscoveryAdvice");
    transformer.applyAdviceToMethod(
        named("createContextData").and(takesArguments(List.class)),
        getClass().getName() + "$ImmutableEventAdvice");
    transformer.applyAdviceToMethod(
        named("createEvent")
            .and(
                takesArguments(
                    is(String.class),
                    named("org.apache.logging.log4j.Marker"),
                    is(String.class),
                    is(StackTraceElement.class),
                    named("org.apache.logging.log4j.Level"),
                    named("org.apache.logging.log4j.message.Message"),
                    is(List.class),
                    is(Throwable.class))),
        getClass().getName() + "$ReusableEventAdvice");
  }

  @SuppressWarnings("unused")
  public static class ServiceProviderDiscoveryAdvice {
    private static volatile boolean observed;

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static void onEnter() {
      observed = true;
    }
  }

  @SuppressWarnings("unused")
  public static class ImmutableEventAdvice {
    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static StringMap onExit(
        @Advice.FieldValue("CONTEXT_DATA_INJECTOR") ContextDataInjector injector,
        @Advice.Return StringMap contextData) {
      StringMap enriched = TraceContext.addIfMissing(injector, contextData);
      if (enriched == null) {
        return contextData;
      }
      if (contextData.isFrozen()) {
        enriched.freeze();
      }
      return enriched;
    }
  }

  @SuppressWarnings("unused")
  public static class ReusableEventAdvice {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.FieldValue("injector") ContextDataInjector injector,
        @Advice.Return LogEvent event) {
      if (event instanceof MutableLogEvent) {
        StringMap enriched = TraceContext.addIfMissing(injector, event.getContextData());
        if (enriched != null) {
          ((MutableLogEvent) event).setContextData(enriched);
        }
      }
    }
  }

  public static class TraceContext {
    private static final String TRACE_ID_KEY = AgentCommonConfig.get().getTraceIdKey();
    private static final String SPAN_ID_KEY = AgentCommonConfig.get().getSpanIdKey();
    private static final String TRACE_FLAGS_KEY = AgentCommonConfig.get().getTraceFlagsKey();

    @Nullable
    static StringMap addIfMissing(ContextDataInjector injector, ReadOnlyStringMap contextData) {
      // A stock injector has already obtained Log4j's cached service providers. A scan that ran
      // with instrumentation installed would have hit ServiceProviderDiscoveryAdvice.
      if (ServiceProviderDiscoveryAdvice.observed) {
        return null;
      }
      Class<?> injectorType = injector.getClass();
      if (injectorType != ForDefaultThreadContextMap.class
          && injectorType != ForCopyOnWriteThreadContextMap.class
          && injectorType != ForGarbageFreeThreadContextMap.class) {
        return null;
      }
      // The event map already includes logger properties and values supplied by the application.
      if (contextData.containsKey(TRACE_ID_KEY)) {
        return null;
      }
      SpanContext span = Span.current().getSpanContext();
      if (!span.isValid()) {
        return null;
      }
      StringMap enriched = new SortedArrayStringMap(contextData);
      enriched.putValue(TRACE_ID_KEY, span.getTraceId());
      if (!contextData.containsKey(SPAN_ID_KEY)) {
        enriched.putValue(SPAN_ID_KEY, span.getSpanId());
      }
      if (!contextData.containsKey(TRACE_FLAGS_KEY)) {
        enriched.putValue(TRACE_FLAGS_KEY, span.getTraceFlags().asHex());
      }
      return enriched;
    }

    private TraceContext() {}
  }
}
