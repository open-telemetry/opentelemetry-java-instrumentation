/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.spi.FilterReply;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.javaagent.testing.common.TestAgentListenerAccess;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

class LogbackMdcExportTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  private static final String TRACE_ID_KEY =
      System.getProperty("otel.instrumentation.common.logging.trace-id-key", "trace_id");
  private static final String SPAN_ID_KEY =
      System.getProperty("otel.instrumentation.common.logging.span-id-key", "span_id");
  private static final String TRACE_FLAGS_KEY =
      System.getProperty("otel.instrumentation.common.logging.trace-flags-key", "trace_flags");
  private static final boolean AFTER_APPENDERS =
      Boolean.getBoolean(
          "otel.instrumentation.logback-appender.experimental.capture-mdc-after-appenders");
  private static final boolean ENRICHMENT =
      !"false".equals(System.getProperty("otel.instrumentation.logback-mdc.enabled"));

  private final Logger logger = (Logger) LoggerFactory.getLogger("mdc-export");
  private final MdcAppender appender = new MdcAppender();

  @BeforeEach
  void setUp() {
    logger.setLevel(Level.INFO);
    logger.setAdditive(false);
    appender.start();
    logger.addAppender(appender);
  }

  @AfterEach
  void tearDown() {
    logger.detachAppender(appender);
    appender.stop();
    MDC.clear();
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void exportsOnlyApplicationMdc(boolean withSpan) {
    MDC.put("request", "application");
    MDC.put("secret", "excluded");
    Runnable log =
        () -> {
          try (Scope ignored = Baggage.builder().put("foo", "synthetic").build().makeCurrent()) {
            SpanContext spanContext = Span.current().getSpanContext();
            logger.info("message");
            assertEnrichment("message", spanContext);
          }
        };
    if (withSpan) {
      testing.runWithSpan("parent", log::run);
    } else {
      log.run();
    }

    assertExportedMdc("message", Attributes.of(stringKey("request"), "application"));
  }

  @ParameterizedTest
  @MethodSource("applicationOwnedKeys")
  void preservesApplicationOwnedKeys(String key) {
    MDC.put(key, "application");
    addFilter(mdc -> {}, FilterReply.NEUTRAL);
    testing.runWithSpan(
        "parent",
        () -> {
          try (Scope ignored = Baggage.builder().put("foo", "synthetic").build().makeCurrent()) {
            logger.info("collision");
          }
        });

    assertExportedMdc("collision", Attributes.of(stringKey(key), "application"));
  }

  private static Stream<String> applicationOwnedKeys() {
    return Stream.of(TRACE_ID_KEY, SPAN_ID_KEY, TRACE_FLAGS_KEY, "service.name", "baggage.foo");
  }

  @Test
  void nestedLoggingFromMdcGetterStillEnrichesApplicationAppender() {
    LoggingEvent event =
        new LoggingEvent(getClass().getName(), logger, Level.INFO, "outer", null, null) {
          private boolean logged;

          @Override
          public Map<String, String> getMDCPropertyMap() {
            if (!logged) {
              logged = true;
              logger.info("nested");
            }
            return super.getMDCPropertyMap();
          }
        };
    MDC.put("request", "application");
    testing.runWithSpan(
        "parent",
        () -> {
          try (Scope ignored = Baggage.builder().put("foo", "synthetic").build().makeCurrent()) {
            logger.callAppenders(event);
            assertEnrichment("nested", Span.current().getSpanContext());
            assertEnrichment("outer", Span.current().getSpanContext());
          }
        });

    assertThat(appender.mdc).containsOnlyKeys("nested", "outer");
    // Nested capture is suppressed by logging call depth, but its application appender still runs.
    assertExportedMdc("outer", Attributes.of(stringKey("request"), "application"));
  }

  @Test
  void nullMdcCanBeExportedAndNormalReadsStillEnrich() {
    addFilter(mdc -> {}, FilterReply.NEUTRAL);
    LoggingEvent event =
        new LoggingEvent(getClass().getName(), logger, Level.INFO, "null MDC", null, null) {
          @Override
          @SuppressWarnings("ReturnsNullCollection")
          public Map<String, String> getMDCPropertyMap() {
            return null;
          }
        };
    testing.runWithSpan(
        "parent",
        () -> {
          try (Scope ignored = Baggage.builder().put("foo", "synthetic").build().makeCurrent()) {
            logger.callAppenders(event);
            assertEnrichment("null MDC", Span.current().getSpanContext());
          }
        });

    assertExportedMdc("null MDC", Attributes.empty());
  }

  @Test
  void restoresExportReadsAndCallDepthAfterGetterThrows() {
    LoggingEvent event =
        new LoggingEvent(getClass().getName(), logger, Level.INFO, "failed mapping", null, null) {
          private boolean fail = true;

          @Override
          public Map<String, String> getMDCPropertyMap() {
            if (fail) {
              fail = false;
              throw new IllegalStateException("MDC getter failed");
            }
            return super.getMDCPropertyMap();
          }
        };
    MDC.put("request", "application");
    testing.runWithSpan(
        "parent",
        () -> {
          try (Scope ignored = Baggage.builder().put("foo", "synthetic").build().makeCurrent()) {
            logger.callAppenders(event);
            assertThat(TestAgentListenerAccess.getAndResetAdviceFailureCount()).isEqualTo(1);
            assertEnrichment("failed mapping", Span.current().getSpanContext());
            logger.info("after failure");
            assertEnrichment("after failure", Span.current().getSpanContext());
          }
        });

    assertExportedMdc("after failure", Attributes.of(stringKey("request"), "application"));
  }

  @Test
  void filtersCanRedactRemoveAndAddMdc() {
    MDC.put("request", "sensitive");
    MDC.put("removed", "sensitive");
    addFilter(
        mdc -> {
          mdc.put("request", "redacted");
          mdc.remove("removed");
          mdc.put("added", "filter");
          mdc.put("otel.event.name", "filtered.event");
        },
        FilterReply.NEUTRAL);

    testing.runWithSpan(
        "parent",
        () -> {
          try (Scope ignored = Baggage.builder().put("foo", "synthetic").build().makeCurrent()) {
            logger.info("filtered");
          }
        });

    testing.waitAndAssertLogRecords(record -> {
      record.hasBody("filtered");
      record.hasEventName(AFTER_APPENDERS ? "filtered.event" : "");
      record.hasAttributes(
          AFTER_APPENDERS
              ? Attributes.of(stringKey("request"), "redacted", stringKey("added"), "filter")
              : Attributes.of(
                  stringKey("request"), "sensitive", stringKey("removed"), "sensitive"));
    });
    if (AFTER_APPENDERS) {
      assertThat(appender.mdc.get("filtered"))
          .containsEntry("request", "redacted")
          .containsEntry("added", "filter")
          .doesNotContainKey("removed");
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void retainedEventKeepsSynchronousMdcEdits(boolean preEnriched) throws InterruptedException {
    if (!AFTER_APPENDERS) {
      return;
    }
    MDC.put("request", "sensitive");
    MDC.put("removed", "sensitive");
    if (preEnriched) {
      MDC.put(TRACE_ID_KEY, "application-trace");
    }
    LoggingEvent event =
        new LoggingEvent(getClass().getName(), logger, Level.INFO, "retained event", null, null);
    addFilter(
        mdc -> {
          mdc.put("request", "redacted");
          mdc.remove("removed");
          if (preEnriched) {
            mdc.remove(TRACE_ID_KEY);
          }
        },
        FilterReply.NEUTRAL);

    testing.runWithSpan("parent", () -> logger.callAppenders(event));
    assertThat(MDC.get("request")).isEqualTo("sensitive");

    AtomicReference<Map<String, String>> retainedMdc = new AtomicReference<>();
    Thread reader = new Thread(() -> retainedMdc.set(event.getMDCPropertyMap()));
    reader.start();
    reader.join();

    assertThat(retainedMdc.get()).containsEntry("request", "redacted").doesNotContainKey("removed");
    if (preEnriched) {
      assertThat(retainedMdc.get()).doesNotContainKey(TRACE_ID_KEY);
    }
    assertExportedMdc("retained event", Attributes.of(stringKey("request"), "redacted"));
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void overriddenGetterRedactionPrecedesTrackedFilterEdits(boolean delegateToOtherGetter) {
    if (!AFTER_APPENDERS) {
      return;
    }
    LoggingEvent event =
        new LoggingEvent(
            getClass().getName(), logger, Level.INFO, "redacted override", null, null) {
          @Override
          public Map<String, String> getMDCPropertyMap() {
            Map<String, String> result =
                new HashMap<>(delegateToOtherGetter ? getMdc() : super.getMDCPropertyMap());
            result.put("private", "redacted");
            result.remove("removed");
            return result;
          }

          @Override
          public Map<String, String> getMdc() {
            return super.getMDCPropertyMap();
          }
        };
    MDC.put("private", "original");
    MDC.put("removed", "original");
    addFilter(mdc -> mdc.put("filter", "edited"), FilterReply.NEUTRAL);
    testing.runWithSpan("parent", () -> logger.callAppenders(event));

    assertThat(appender.mdc.get("redacted override"))
        .containsEntry("private", "redacted")
        .containsEntry("filter", "edited")
        .doesNotContainKey("removed");
    assertExportedMdc(
        "redacted override",
        Attributes.of(stringKey("private"), "redacted", stringKey("filter"), "edited"));
  }

  @ParameterizedTest
  @MethodSource("applicationOwnedKeys")
  void filtersCanOverwriteApplicationCollisions(String key) {
    MDC.put(key, "application");
    addFilter(mdc -> mdc.put(key, "edited"), FilterReply.NEUTRAL);
    testing.runWithSpan(
        "parent",
        () -> {
          try (Scope ignored = Baggage.builder().put("foo", "synthetic").build().makeCurrent()) {
            logger.info("edited collision");
          }
        });

    assertExportedMdc(
        "edited collision",
        Attributes.of(stringKey(key), AFTER_APPENDERS ? "edited" : "application"));
    if (AFTER_APPENDERS) {
      assertThat(appender.mdc.get("edited collision")).containsEntry(key, "edited");
    }
  }

  @ParameterizedTest
  @MethodSource("applicationOwnedKeys")
  void filtersCanRemoveApplicationCollisions(String key) {
    MDC.put(key, "application");
    addFilter(mdc -> mdc.remove(key), FilterReply.NEUTRAL);
    testing.runWithSpan(
        "parent",
        () -> {
          try (Scope ignored = Baggage.builder().put("foo", "synthetic").build().makeCurrent()) {
            logger.info("removed collision");
          }
        });

    assertExportedMdc(
        "removed collision",
        AFTER_APPENDERS ? Attributes.empty() : Attributes.of(stringKey(key), "application"));
    if (AFTER_APPENDERS) {
      assertThat(appender.mdc.get("removed collision")).doesNotContainKey(key);
    }
  }

  @Test
  void preEnrichedEventRemainsUnenrichedAfterFilterRemovesTraceId() {
    if (!AFTER_APPENDERS) {
      return;
    }
    MDC.put(TRACE_ID_KEY, "application-trace");
    MDC.put("request", "sensitive");
    addFilter(
        mdc -> {
          assertThat(mdc)
              .containsEntry(TRACE_ID_KEY, "application-trace")
              .doesNotContainKeys(SPAN_ID_KEY, TRACE_FLAGS_KEY, "service.name", "baggage.foo");
          mdc.remove(TRACE_ID_KEY);
          mdc.put("request", "redacted");
        },
        FilterReply.NEUTRAL);
    testing.runWithSpan(
        "parent",
        () -> {
          try (Scope ignored = Baggage.builder().put("foo", "synthetic").build().makeCurrent()) {
            logger.info("pre-enriched");
          }
        });

    assertThat(appender.mdc.get("pre-enriched"))
        .containsOnlyKeys("request")
        .containsEntry("request", "redacted");
    assertExportedMdc("pre-enriched", Attributes.of(stringKey("request"), "redacted"));
  }

  @Test
  void denyingOneAppenderDoesNotDropExport() {
    MDC.put("request", "sensitive");
    addFilter(mdc -> mdc.put("request", "redacted"), FilterReply.DENY);
    MdcAppender other = new MdcAppender();
    other.start();
    logger.addAppender(other);
    try {
      logger.info("denied appender");
      assertThat(appender.mdc).isEmpty();
      assertThat(other.mdc).containsOnlyKeys("denied appender");
      if (AFTER_APPENDERS) {
        assertThat(other.mdc.get("denied appender")).containsEntry("request", "redacted");
      }
      assertExportedMdc(
          "denied appender",
          Attributes.of(stringKey("request"), AFTER_APPENDERS ? "redacted" : "sensitive"));
    } finally {
      logger.detachAppender(other);
      other.stop();
    }
  }

  @Test
  void filterWritesAreApplicationOwnedEvenWhenEqualToEnrichment() {
    if (!ENRICHMENT) {
      return;
    }
    addFilter(mdc -> mdc.put("baggage.foo", mdc.get("baggage.foo")), FilterReply.NEUTRAL);
    try (Scope ignored = Baggage.builder().put("foo", "synthetic").build().makeCurrent()) {
      logger.info("explicit synthetic value");
    }
    assertExportedMdc(
        "explicit synthetic value",
        AFTER_APPENDERS
            ? Attributes.of(stringKey("baggage.foo"), "synthetic")
            : Attributes.empty());
  }

  @Test
  void nestedLoggingFromFilterDoesNotDuplicateExport() {
    MDC.put("request", "sensitive");
    addFilter(
        mdc -> {
          mdc.put("request", "redacted");
          logger.info("nested filter");
        },
        FilterReply.NEUTRAL);
    logger.info("outer filter");

    // AppenderBase suppresses reentrant calls to itself.
    assertThat(appender.mdc).containsOnlyKeys("outer filter");
    assertExportedMdc(
        "outer filter",
        Attributes.of(stringKey("request"), AFTER_APPENDERS ? "redacted" : "sensitive"));
    logger.info("next dispatch");
    testing.waitAndAssertLogRecords(
        record -> record.hasBody("outer filter"), record -> record.hasBody("next dispatch"));
  }

  @Test
  void unrelatedGetterReadsAreNotTracked() {
    LoggingEvent event =
        new LoggingEvent(getClass().getName(), logger, Level.INFO, "unrelated", null, null);
    assertThat(event.getMDCPropertyMap()).isSameAs(event.getMDCPropertyMap());
    assertThat(event.getMDCPropertyMap()).isEmpty();
    assertThat(testing.logRecords()).isEmpty();
  }

  @Test
  void abortedDispatchDropsOptInExportAndRestoresState() {
    AtomicReference<ILoggingEvent> retained = new AtomicReference<>();
    IllegalStateException failure = new IllegalStateException("dispatch aborted");
    MdcAppender throwing =
        new MdcAppender() {
          @Override
          public synchronized void doAppend(ILoggingEvent event) {
            retained.set(event);
            throw failure;
          }
        };
    throwing.start();
    MDC.put("request", "sensitive");
    MDC.put("removed", "sensitive");
    addFilter(
        mdc -> {
          mdc.put("request", "redacted");
          mdc.remove("removed");
        },
        FilterReply.NEUTRAL);
    logger.addAppender(throwing);
    try {
      assertThatThrownBy(() -> logger.info("aborted")).isSameAs(failure);
    } finally {
      logger.detachAppender(throwing);
      throwing.stop();
    }
    if (AFTER_APPENDERS) {
      assertThat(retained.get().getMDCPropertyMap())
          .containsEntry("request", "redacted")
          .doesNotContainKey("removed");
    }
    logger.info("successful");
    if (AFTER_APPENDERS) {
      assertExportedMdc("successful", Attributes.of(stringKey("request"), "redacted"));
    } else {
      testing.waitAndAssertLogRecords(
          record ->
              record
                  .hasBody("aborted")
                  .hasAttributes(
                      Attributes.of(
                          stringKey("request"), "sensitive", stringKey("removed"), "sensitive")),
          record ->
              record
                  .hasBody("successful")
                  .hasAttributes(
                      Attributes.of(
                          stringKey("request"), "sensitive", stringKey("removed"), "sensitive")));
    }
  }

  @Test
  void exportUsesOriginContextWhenFilterChangesCurrentContext() {
    Scope[] filterScope = new Scope[1];
    addFilter(mdc -> filterScope[0] = Context.root().makeCurrent(), FilterReply.NEUTRAL);
    testing.runWithSpan(
        "origin",
        () -> {
          try {
            logger.info("origin context");
          } finally {
            if (filterScope[0] != null) {
              filterScope[0].close();
            }
          }
        });
    testing.waitAndAssertLogRecords(record ->
        record
            .hasBody("origin context")
            .hasSpanContext(testing.spans().get(0).getSpanContext())
            .hasAttributes(Attributes.empty()));
  }

  @Test
  void exportPreservesEventTimestamp() {
    long timestamp = 1_234_567_890L;
    LoggingEvent event =
        new LoggingEvent(getClass().getName(), logger, Level.INFO, "timestamp", null, null);
    event.setTimeStamp(timestamp);
    addFilter(mdc -> {}, FilterReply.NEUTRAL);
    logger.callAppenders(event);

    testing.waitAndAssertLogRecords(record ->
        record
            .hasBody("timestamp")
            .hasAttributes(Attributes.empty())
            .satisfies(data ->
                assertThat(data.getTimestampEpochNanos())
                    .isEqualTo(MILLISECONDS.toNanos(timestamp))));
  }

  @Test
  void failedFilterGetterDropsOptInExportEvenWhenAppenderCatchesException() {
    LoggingEvent event =
        new LoggingEvent(getClass().getName(), logger, Level.INFO, "getter failure", null, null) {
          private int reads;

          @Override
          public Map<String, String> getMDCPropertyMap() {
            if (++reads == 2) {
              throw new IllegalStateException("filter getter failed");
            }
            return super.getMDCPropertyMap();
          }
        };
    MDC.put("request", "sensitive");
    addFilter(mdc -> mdc.put("request", "redacted"), FilterReply.NEUTRAL);
    logger.callAppenders(event);
    assertThat(appender.mdc).isEmpty();
    logger.info("after filter failure");

    if (AFTER_APPENDERS) {
      assertExportedMdc("after filter failure", Attributes.of(stringKey("request"), "redacted"));
    } else {
      testing.waitAndAssertLogRecords(
          record ->
              record
                  .hasBody("getter failure")
                  .hasAttributes(Attributes.of(stringKey("request"), "sensitive")),
          record ->
              record
                  .hasBody("after filter failure")
                  .hasAttributes(Attributes.of(stringKey("request"), "sensitive")));
    }
  }

  @Test
  void captureFailureDuringMappingDropsOptInExportAndRestoresState() {
    LoggingEvent event =
        new LoggingEvent(getClass().getName(), logger, Level.INFO, "mapping failure", null, null) {
          private int reads;

          @Override
          public String getFormattedMessage() {
            try {
              getMDCPropertyMap();
            } catch (IllegalStateException ignored) {
              // Custom events may handle their own getter failures.
            }
            return super.getFormattedMessage();
          }

          @Override
          public Map<String, String> getMDCPropertyMap() {
            if (++reads == 3) {
              throw new IllegalStateException("mapping getter failed");
            }
            return super.getMDCPropertyMap();
          }
        };
    MDC.put("request", "sensitive");
    logger.callAppenders(event);
    assertThat(TestAgentListenerAccess.getAndResetAdviceFailureCount())
        .isEqualTo(AFTER_APPENDERS ? 1 : 0);
    logger.info("after mapping failure");
    if (AFTER_APPENDERS) {
      assertExportedMdc("after mapping failure", Attributes.of(stringKey("request"), "sensitive"));
    } else {
      testing.waitAndAssertLogRecords(
          record ->
              record
                  .hasBody("mapping failure")
                  .hasAttributes(Attributes.of(stringKey("request"), "sensitive")),
          record ->
              record
                  .hasBody("after mapping failure")
                  .hasAttributes(Attributes.of(stringKey("request"), "sensitive")));
    }
  }

  @Test
  void retainedEventKeepsRedactionWhenMappingFails() {
    if (!AFTER_APPENDERS) {
      return;
    }
    boolean[] failMapping = {false};
    LoggingEvent event =
        new LoggingEvent(getClass().getName(), logger, Level.INFO, "mapping fails", null, null) {
          @Override
          public String getFormattedMessage() {
            if (failMapping[0]) {
              throw new IllegalStateException("mapping failed");
            }
            return super.getFormattedMessage();
          }
        };
    MDC.put("request", "sensitive");
    MDC.put("removed", "sensitive");
    addFilter(
        mdc -> {
          mdc.put("request", "redacted");
          mdc.remove("removed");
          failMapping[0] = true;
        },
        FilterReply.NEUTRAL);

    logger.callAppenders(event);
    assertThat(TestAgentListenerAccess.getAndResetAdviceFailureCount()).isEqualTo(1);
    assertThat(event.getMDCPropertyMap())
        .containsEntry("request", "redacted")
        .doesNotContainKey("removed");
    assertThat(MDC.get("request")).isEqualTo("sensitive");
    logger.info("next");
    assertExportedMdc("next", Attributes.of(stringKey("request"), "redacted"));
  }

  private void addFilter(Consumer<Map<String, String>> edits, FilterReply reply) {
    Filter<ILoggingEvent> filter =
        new Filter<ILoggingEvent>() {
          @Override
          public FilterReply decide(ILoggingEvent event) {
            Map<String, String> mdc = event.getMDCPropertyMap();
            if (AFTER_APPENDERS) {
              assertThat(event.getMDCPropertyMap()).isSameAs(mdc);
            }
            edits.accept(mdc);
            return reply;
          }
        };
    filter.start();
    appender.addFilter(filter);
  }

  private void assertEnrichment(String message, SpanContext spanContext) {
    Map<String, String> mdc = appender.mdc.get(message);
    if (!ENRICHMENT) {
      assertThat(mdc)
          .doesNotContainKeys(
              "service.name", "baggage.foo", TRACE_ID_KEY, SPAN_ID_KEY, TRACE_FLAGS_KEY);
      return;
    }
    assertThat(mdc)
        .containsEntry("service.name", "mdc-export-test")
        .containsEntry("baggage.foo", "synthetic");
    if (spanContext.isValid()) {
      assertThat(mdc)
          .containsEntry(TRACE_ID_KEY, spanContext.getTraceId())
          .containsEntry(SPAN_ID_KEY, spanContext.getSpanId())
          .containsEntry(TRACE_FLAGS_KEY, spanContext.getTraceFlags().asHex());
    } else {
      assertThat(mdc).doesNotContainKeys(TRACE_ID_KEY, SPAN_ID_KEY, TRACE_FLAGS_KEY);
    }
  }

  private static void assertExportedMdc(String message, Attributes expected) {
    testing.waitAndAssertLogRecords(record -> {
      record.hasBody(message);
      record.hasAttributes(expected);
    });
  }

  private static class MdcAppender extends AppenderBase<ILoggingEvent> {
    final Map<String, Map<String, String>> mdc = new LinkedHashMap<>();

    @Override
    protected void append(ILoggingEvent event) {
      mdc.put(event.getMessage(), new HashMap<>(event.getMDCPropertyMap()));
    }
  }
}
