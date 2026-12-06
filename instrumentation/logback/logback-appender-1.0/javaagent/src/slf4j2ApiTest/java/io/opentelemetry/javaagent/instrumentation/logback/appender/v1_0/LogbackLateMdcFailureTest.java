/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.appender.v1_0;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.AsyncAppender;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.core.AppenderBase;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.spi.FilterReply;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.slf4j.event.KeyValuePair;

class LogbackLateMdcFailureTest {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @ParameterizedTest
  @ValueSource(ints = {0, 1, 2})
  void asyncWorkerSeesDetachedSanitizedMdcBeforeDispatchCompletes(int preprocessing) {
    if (!Boolean.getBoolean(
        "otel.instrumentation.logback-appender.experimental.capture-mdc-after-appenders")) {
      return;
    }
    Logger logger = (Logger) LoggerFactory.getLogger("async-mdc");
    logger.setLevel(Level.INFO);
    logger.setAdditive(false);
    CountDownLatch observed = new CountDownLatch(1);
    AtomicBoolean workerCompleted = new AtomicBoolean();
    AtomicReference<Map<String, String>> workerMdc = new AtomicReference<>();
    AppenderBase<ILoggingEvent> worker =
        new AppenderBase<ILoggingEvent>() {
          @Override
          protected void append(ILoggingEvent event) {
            try {
              Map<String, String> mdc = event.getMDCPropertyMap();
              workerMdc.set(new HashMap<>(mdc));
              mdc.put("request", "worker edit");
              mdc.put("worker", "only");
            } finally {
              observed.countDown();
            }
          }
        };
    worker.start();
    AsyncAppender async =
        preprocessing == 0
            ? new AsyncAppender()
            : new AsyncAppender() {
              @Override
              protected void preprocess(ILoggingEvent event) {
                if (preprocessing == 2) {
                  super.preprocess(event);
                } else {
                  event.prepareForDeferredProcessing();
                }
                event.getMDCPropertyMap().put("request", "preprocess redacted");
              }
            };
    async.setContext(logger.getLoggerContext());
    async.addAppender(worker);
    Filter<ILoggingEvent> sanitizer =
        new Filter<ILoggingEvent>() {
          @Override
          public FilterReply decide(ILoggingEvent event) {
            event.getMDCPropertyMap().put("request", "redacted");
            event.getMDCPropertyMap().remove("removed");
            return FilterReply.NEUTRAL;
          }
        };
    sanitizer.start();
    async.addFilter(sanitizer);
    async.start();
    AppenderBase<ILoggingEvent> waitForWorker =
        new AppenderBase<ILoggingEvent>() {
          @Override
          protected void append(ILoggingEvent event) {
            try {
              workerCompleted.set(observed.await(10, SECONDS));
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
          }
        };
    waitForWorker.start();
    logger.addAppender(async);
    logger.addAppender(waitForWorker);
    MDC.put("request", "sensitive");
    MDC.put("removed", "sensitive");
    try {
      logger.info("async");
      assertThat(workerCompleted).isTrue();
      String expected = preprocessing == 0 ? "redacted" : "preprocess redacted";
      assertThat(workerMdc.get()).containsEntry("request", expected).doesNotContainKey("removed");
      assertThat(MDC.get("request")).isEqualTo("sensitive");
      testing.waitAndAssertLogRecords(record ->
          record
              .hasBody("async")
              .satisfies(data -> {
                assertThat(data.getAttributes().get(stringKey("request"))).isEqualTo(expected);
                assertThat(data.getAttributes().get(stringKey("removed"))).isNull();
                assertThat(data.getAttributes().get(stringKey("worker"))).isNull();
              }));
    } finally {
      logger.detachAppender(async);
      logger.detachAppender(waitForWorker);
      async.stop();
      worker.stop();
      waitForWorker.stop();
      MDC.clear();
    }
  }

  @Test
  void caughtMdcFailureDuringKeyValueMappingDropsOptInRecord() {
    Logger logger = (Logger) LoggerFactory.getLogger("late-mdc-failure");
    logger.setLevel(Level.INFO);
    logger.setAdditive(false);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      LoggingEvent event =
          new LoggingEvent(getClass().getName(), logger, Level.INFO, "failed", null, null) {
            private int keyValueReads;
            private boolean failMdc;

            @Override
            public List<KeyValuePair> getKeyValuePairs() {
              if (++keyValueReads == 2) {
                failMdc = true;
                try {
                  getMDCPropertyMap();
                } catch (IllegalStateException ignored) {
                  // Custom events may handle their own getter failures.
                } finally {
                  failMdc = false;
                }
              }
              return super.getKeyValuePairs();
            }

            @Override
            public Map<String, String> getMDCPropertyMap() {
              if (failMdc) {
                throw new IllegalStateException("MDC getter failed");
              }
              return super.getMDCPropertyMap();
            }
          };
      logger.callAppenders(event);
      logger.info("next");

      if (Boolean.getBoolean(
          "otel.instrumentation.logback-appender.experimental.capture-mdc-after-appenders")) {
        testing.waitAndAssertLogRecords(record -> record.hasBody("next"));
      } else {
        testing.waitAndAssertLogRecords(
            record -> record.hasBody("failed"), record -> record.hasBody("next"));
      }
    } finally {
      logger.detachAppender(appender);
      appender.stop();
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void caughtGetterFailurePreservesSanitizedMdc(boolean asyncDispatch) {
    if (!Boolean.getBoolean(
        "otel.instrumentation.logback-appender.experimental.capture-mdc-after-appenders")) {
      return;
    }
    Logger logger = (Logger) LoggerFactory.getLogger("caught-mdc-failure");
    logger.setLevel(Level.INFO);
    logger.setAdditive(false);
    CountDownLatch asyncRead = new CountDownLatch(1);
    AtomicReference<Map<String, String>> asyncMdc = new AtomicReference<>();
    AtomicReference<Map<String, String>> laterAppenderMdc = new AtomicReference<>();
    AtomicBoolean failNextMdcRead = new AtomicBoolean();
    AtomicBoolean getterFailureCaught = new AtomicBoolean();
    LoggingEvent failedEvent =
        new LoggingEvent(getClass().getName(), logger, Level.INFO, "caught failure", null, null) {
          @Override
          public Map<String, String> getMDCPropertyMap() {
            if (failNextMdcRead.compareAndSet(true, false)) {
              throw new IllegalStateException("MDC getter failed");
            }
            return super.getMDCPropertyMap();
          }
        };
    Filter<ILoggingEvent> sanitizer =
        new Filter<ILoggingEvent>() {
          @Override
          public FilterReply decide(ILoggingEvent event) {
            Map<String, String> mdc = event.getMDCPropertyMap();
            mdc.put("request", "redacted");
            mdc.remove("secret");
            if (!asyncDispatch && event == failedEvent) {
              failNextMdcRead.set(true);
            }
            return FilterReply.NEUTRAL;
          }
        };
    sanitizer.start();

    AppenderBase<ILoggingEvent> catchingAppender =
        new AppenderBase<ILoggingEvent>() {
          @Override
          protected void append(ILoggingEvent event) {
            if (event == failedEvent) {
              try {
                event.getMDCPropertyMap();
              } catch (IllegalStateException ignored) {
                getterFailureCaught.set(true);
              }
            }
          }
        };
    Filter<ILoggingEvent> catchFailure =
        new Filter<ILoggingEvent>() {
          @Override
          public FilterReply decide(ILoggingEvent event) {
            if (asyncDispatch && event == failedEvent) {
              try {
                if (!asyncRead.await(10, SECONDS)) {
                  throw new IllegalStateException("Async appender did not read the event");
                }
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
              }
              failNextMdcRead.set(true);
            }
            return FilterReply.NEUTRAL;
          }
        };
    catchFailure.start();
    catchingAppender.addFilter(catchFailure);
    if (!asyncDispatch) {
      catchingAppender.addFilter(sanitizer);
    }
    catchingAppender.start();

    AsyncAppender async = new AsyncAppender();
    AppenderBase<ILoggingEvent> worker =
        new AppenderBase<ILoggingEvent>() {
          @Override
          protected void append(ILoggingEvent event) {
            asyncMdc.set(new HashMap<>(event.getMDCPropertyMap()));
            asyncRead.countDown();
          }
        };
    if (asyncDispatch) {
      async.setContext(logger.getLoggerContext());
      worker.start();
      async.addAppender(worker);
      async.addFilter(sanitizer);
      async.start();
      logger.addAppender(async);
    }
    logger.addAppender(catchingAppender);
    AppenderBase<ILoggingEvent> laterAppender =
        new AppenderBase<ILoggingEvent>() {
          @Override
          protected void append(ILoggingEvent event) {
            if (event == failedEvent) {
              laterAppenderMdc.set(new HashMap<>(event.getMDCPropertyMap()));
            }
          }
        };
    laterAppender.start();
    logger.addAppender(laterAppender);
    MDC.put("request", "sensitive");
    MDC.put("secret", "original secret");
    try {
      logger.callAppenders(failedEvent);
      assertThat(getterFailureCaught).isTrue();
      assertThat(laterAppenderMdc.get())
          .containsEntry("request", "redacted")
          .doesNotContainKey("secret");
      assertThat(failedEvent.getMDCPropertyMap())
          .containsEntry("request", "redacted")
          .doesNotContainKey("secret");
      if (asyncDispatch) {
        assertThat(asyncMdc.get()).containsEntry("request", "redacted").doesNotContainKey("secret");
      }

      logger.info("after caught failure");
      testing.waitAndAssertLogRecords(record ->
          record
              .hasBody("after caught failure")
              .satisfies(data -> {
                assertThat(data.getAttributes().get(stringKey("request"))).isEqualTo("redacted");
                assertThat(data.getAttributes().get(stringKey("secret"))).isNull();
              }));
      assertThat(testing.logRecords()).hasSize(1);
    } finally {
      logger.detachAppender(catchingAppender);
      catchingAppender.stop();
      logger.detachAppender(laterAppender);
      laterAppender.stop();
      if (asyncDispatch) {
        logger.detachAppender(async);
        async.stop();
        worker.stop();
      }
      MDC.clear();
    }
  }

  @Test
  @SuppressWarnings({"deprecation", "NonApiType"})
  void incompatibleCovariantMdcGetterDropsOptInRecord() {
    if (!Boolean.getBoolean(
        "otel.instrumentation.logback-appender.experimental.capture-mdc-after-appenders")) {
      return;
    }
    Logger logger = (Logger) LoggerFactory.getLogger("covariant-mdc");
    logger.setLevel(Level.INFO);
    logger.setAdditive(false);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    Filter<ILoggingEvent> filter =
        new Filter<ILoggingEvent>() {
          @Override
          public FilterReply decide(ILoggingEvent event) {
            event.getMdc().remove("request");
            return FilterReply.NEUTRAL;
          }
        };
    filter.start();
    appender.addFilter(filter);
    logger.addAppender(appender);
    MDC.put("request", "sensitive");
    LoggingEvent event =
        new LoggingEvent(
            getClass().getName(), logger, Level.INFO, "covariant failure", null, null) {
          @Override
          public HashMap<String, String> getMdc() {
            return new HashMap<>(super.getMDCPropertyMap());
          }
        };

    try {
      logger.callAppenders(event);
      logger.info("next");

      assertThat(event.getMdc()).containsEntry("request", "sensitive");
      testing.waitAndAssertLogRecords(record -> record.hasBody("next"));
    } finally {
      logger.detachAppender(appender);
      appender.stop();
      MDC.clear();
    }
  }
}
