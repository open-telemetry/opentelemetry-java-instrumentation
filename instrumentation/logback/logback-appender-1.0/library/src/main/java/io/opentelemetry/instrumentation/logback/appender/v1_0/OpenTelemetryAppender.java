/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.logback.appender.v1_0;

import static io.opentelemetry.instrumentation.logback.appender.v1_0.internal.AttributeSelectors.split;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.UnsynchronizedAppenderBase;
import ch.qos.logback.core.spi.AppenderAttachable;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.logback.appender.v1_0.internal.AttributeSelectors;
import io.opentelemetry.instrumentation.logback.appender.v1_0.internal.LoggingEventMapper;
import io.opentelemetry.instrumentation.logback.mdc.v1_0.internal.MdcContext;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import org.slf4j.ILoggerFactory;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

public class OpenTelemetryAppender extends UnsynchronizedAppenderBase<ILoggingEvent> {

  private boolean captureExperimentalAttributes = false;
  private boolean captureCodeAttributes = false;
  private boolean captureMarkerAttribute = false;
  private boolean captureTemplate = false;
  private boolean captureArguments = false;
  @Nullable private IncludeExclude mdcAttributes;
  @Nullable private String mdcAttributesIncluded;
  @Nullable private String mdcAttributesExcluded;
  @Nullable private String captureMdcAttributes;
  private final AtomicBoolean deprecatedMdcAttributesWarningLogged = new AtomicBoolean();
  @Nullable private IncludeExclude structuredAttributes;
  @Nullable private String structuredAttributesIncluded;
  @Nullable private String structuredAttributesExcluded;
  @Nullable private IncludeExclude loggerContextAttributes;
  @Nullable private String loggerContextAttributesIncluded;
  @Nullable private String loggerContextAttributesExcluded;
  @Nullable private Boolean captureLoggerContext;
  private final AtomicBoolean deprecatedLoggerContextAttributesWarningLogged = new AtomicBoolean();

  private volatile OpenTelemetry openTelemetry;
  private LoggingEventMapper mapper;

  private int numLogsCapturedBeforeOtelInstall = 1000;
  private BlockingQueue<LoggingEventToReplay> eventsToReplay =
      new ArrayBlockingQueue<>(numLogsCapturedBeforeOtelInstall);
  private final AtomicBoolean replayLimitWarningLogged = new AtomicBoolean();
  private final AtomicBoolean asyncAppenderWarningLogged = new AtomicBoolean();

  private final ReadWriteLock lock = new ReentrantReadWriteLock();

  public OpenTelemetryAppender() {}

  /**
   * Installs the {@code openTelemetry} instance on any {@link OpenTelemetryAppender}s identified in
   * the {@link LoggerContext}.
   */
  public static void install(OpenTelemetry openTelemetry) {
    forEachAppender(appender -> appender.setOpenTelemetry(openTelemetry));
  }

  // only used by tests
  static void resetForTest() {
    forEachAppender(OpenTelemetryAppender::resetAppenderForTest);
  }

  private static void forEachAppender(Consumer<OpenTelemetryAppender> consumer) {
    ILoggerFactory loggerFactorySpi = LoggerFactory.getILoggerFactory();
    if (!(loggerFactorySpi instanceof LoggerContext)) {
      return;
    }
    LoggerContext loggerContext = (LoggerContext) loggerFactorySpi;
    for (Logger logger : loggerContext.getLoggerList()) {
      logger
          .iteratorForAppenders()
          .forEachRemaining(appender -> forEachAppender(consumer, appender));
    }
  }

  private static void forEachAppender(
      Consumer<OpenTelemetryAppender> consumer, Appender<?> appender) {
    if (appender instanceof OpenTelemetryAppender) {
      consumer.accept((OpenTelemetryAppender) appender);
    } else if (appender instanceof AppenderAttachable) {
      ((AppenderAttachable<?>) appender)
          .iteratorForAppenders()
          .forEachRemaining(a -> forEachAppender(consumer, a));
    }
  }

  @Override
  public void start() {
    mapper =
        LoggingEventMapper.builder()
            .setMdcReader(event -> MdcContext.getApplicationMdc(event.getMDCPropertyMap()))
            .setCaptureExperimentalAttributes(captureExperimentalAttributes)
            .setMdcAttributes(resolveMdcAttributes())
            .setCaptureCodeAttributes(captureCodeAttributes)
            .setCaptureMarkerAttribute(captureMarkerAttribute)
            .setStructuredAttributes(resolveStructuredAttributes())
            .setLoggerContextAttributes(resolveLoggerContextAttributes())
            .setCaptureTemplate(captureTemplate)
            .setCaptureArguments(captureArguments)
            .build();
    eventsToReplay = new ArrayBlockingQueue<>(numLogsCapturedBeforeOtelInstall);
    super.start();
  }

  private void checkAsyncAppenderConfiguration() {
    if (asyncAppenderWarningLogged.get() || !(getContext() instanceof LoggerContext)) {
      return;
    }
    LoggerContext loggerContext = (LoggerContext) getContext();
    Set<Appender<?>> path = Collections.newSetFromMap(new IdentityHashMap<>());
    for (Logger logger : loggerContext.getLoggerList()) {
      logger
          .iteratorForAppenders()
          .forEachRemaining(appender -> checkAsyncAppenderConfiguration(appender, null, path));
    }
  }

  private void checkAsyncAppenderConfiguration(
      Appender<?> appender, @Nullable Appender<?> asyncAppender, Set<Appender<?>> path) {
    if (!path.add(appender)) {
      return;
    }
    if (appender == this && asyncAppender != null) {
      if (asyncAppenderWarningLogged.compareAndSet(false, true)) {
        addWarn(
            "OpenTelemetryAppender '"
                + getName()
                + "' is downstream of AsyncAppender '"
                + asyncAppender.getName()
                + "'. This loses trace/span correlation because OpenTelemetry context is not"
                + " propagated to the async worker. Attach OpenTelemetryAppender directly to the"
                + " logger and use SDK batch export instead; keep console/file appenders async"
                + " separately.");
      }
    } else if (appender instanceof AppenderAttachable) {
      Appender<?> boundary = isAsyncAppender(appender) ? appender : asyncAppender;
      ((AppenderAttachable<?>) appender)
          .iteratorForAppenders()
          .forEachRemaining(child -> checkAsyncAppenderConfiguration(child, boundary, path));
    }
    path.remove(appender);
  }

  private static boolean isAsyncAppender(Appender<?> appender) {
    // AsyncAppenderBase is absent in the earliest supported Logback versions.
    for (Class<?> type = appender.getClass(); type != null; type = type.getSuperclass()) {
      if (type.getName().equals("ch.qos.logback.core.AsyncAppenderBase")) {
        return true;
      }
    }
    return false;
  }

  @Nullable
  private Predicate<String> resolveMdcAttributes() {
    Predicate<String> selector = AttributeSelectors.create(mdcAttributes);
    if (selector == null) {
      selector =
          AttributeSelectors.create(
              IncludeExclude.builder()
                  .setIncluded(split(mdcAttributesIncluded))
                  .setExcluded(split(mdcAttributesExcluded))
                  .build());
    }
    if (selector != null) {
      return selector;
    }
    Predicate<String> deprecatedSelector =
        AttributeSelectors.createDeprecated(split(captureMdcAttributes));
    if (deprecatedSelector != null
        && deprecatedMdcAttributesWarningLogged.compareAndSet(false, true)) {
      addWarn(
          "The captureMdcAttributes setting of the OpenTelemetry appender and the"
              + " otel.instrumentation.logback-appender.experimental.capture-mdc-attributes"
              + " property are deprecated and may be removed in the next minor release. Use"
              + " mdcAttributesIncluded, mdcAttributesExcluded, or"
              + " otel.instrumentation.logback-appender.experimental.mdc-attributes.included"
              + " instead.");
    }
    return deprecatedSelector;
  }

  private Predicate<String> resolveStructuredAttributes() {
    Predicate<String> selector = AttributeSelectors.create(structuredAttributes);
    if (selector == null) {
      selector =
          AttributeSelectors.create(
              IncludeExclude.builder()
                  .setIncluded(split(structuredAttributesIncluded))
                  .setExcluded(split(structuredAttributesExcluded))
                  .build());
    }
    return selector == null ? value -> true : selector;
  }

  @Nullable
  private Predicate<String> resolveLoggerContextAttributes() {
    Predicate<String> selector = AttributeSelectors.create(loggerContextAttributes);
    if (selector == null) {
      selector =
          AttributeSelectors.create(
              IncludeExclude.builder()
                  .setIncluded(split(loggerContextAttributesIncluded))
                  .setExcluded(split(loggerContextAttributesExcluded))
                  .build());
    }
    if (selector != null) {
      return selector;
    }
    if (captureLoggerContext != null
        && deprecatedLoggerContextAttributesWarningLogged.compareAndSet(false, true)) {
      addWarn(
          "The captureLoggerContext setting of the OpenTelemetry appender and the"
              + " otel.instrumentation.logback-appender.experimental"
              + ".capture-logger-context-attributes property are deprecated and may be removed in"
              + " the next minor release. Use loggerContextAttributesIncluded,"
              + " loggerContextAttributesExcluded, or otel.instrumentation.logback-appender"
              + ".experimental.logger-context-attributes.included instead.");
    }
    return AttributeSelectors.createDeprecated(captureLoggerContext);
  }

  @SuppressWarnings("SystemOut")
  @Override
  protected void append(ILoggingEvent event) {
    OpenTelemetry openTelemetry = this.openTelemetry;
    if (openTelemetry != null) {
      // optimization to avoid locking after the OpenTelemetry instance is set
      emit(openTelemetry, event);
      return;
    }

    LoggingEventToReplay logEventToReplay =
        new LoggingEventToReplay(event, captureExperimentalAttributes, captureCodeAttributes);
    boolean logReplayLimitWarning = false;
    Lock readLock = lock.readLock();
    readLock.lock();
    try {
      openTelemetry = this.openTelemetry;
      if (openTelemetry == null) {
        logReplayLimitWarning =
            !eventsToReplay.offer(logEventToReplay) && !replayLimitWarningLogged.getAndSet(true);
      }
    } finally {
      readLock.unlock();
    }
    if (logReplayLimitWarning) {
      String message =
          "numLogsCapturedBeforeOtelInstall value of the OpenTelemetry appender is too small.";
      System.err.println(message);
    }
    if (openTelemetry != null) {
      emit(openTelemetry, event);
    }
  }

  /**
   * Sets whether experimental attributes should be set to logs. These attributes may be changed or
   * removed in the future, so only enable this if you know you do not require attributes filled by
   * this instrumentation to be stable across versions.
   */
  public void setCaptureExperimentalAttributes(boolean captureExperimentalAttributes) {
    this.captureExperimentalAttributes = captureExperimentalAttributes;
  }

  /**
   * Sets whether the code attributes (file name, class name, method name and line number) should be
   * set to logs. Enabling these attributes can potentially impact performance (see
   * https://logback.qos.ch/manual/layouts.html).
   *
   * @param captureCodeAttributes To enable or disable the code attributes (file name, class name,
   *     method name and line number)
   */
  public void setCaptureCodeAttributes(boolean captureCodeAttributes) {
    this.captureCodeAttributes = captureCodeAttributes;
  }

  /**
   * Sets whether the marker attribute should be set to logs.
   *
   * @param captureMarkerAttribute To enable or disable capturing the marker attribute
   */
  public void setCaptureMarkerAttribute(boolean captureMarkerAttribute) {
    this.captureMarkerAttribute = captureMarkerAttribute;
  }

  /**
   * Configures the structured attributes copied from SLF4J key value pairs, Logstash markers, and
   * Logstash structured arguments.
   *
   * <p>Keys and selector patterns are matched case-sensitively. {@code ?} matches any single
   * character and {@code *} matches any number of characters, including none. Excluded patterns
   * take precedence over included patterns. A selector with only excluded patterns captures every
   * structured attribute that it does not exclude. Excluding {@code *} captures none.
   *
   * <p>A {@code null} or empty selector leaves this appender without a programmatic selector, in
   * which case attributes are selected by {@link #setStructuredAttributesIncluded(String)} and
   * {@link #setStructuredAttributesExcluded(String)}. When these are also absent or empty, all
   * structured attributes are captured. Only a non-empty selector configured with this method takes
   * precedence over the XML settings. MDC and logger context attributes are configured separately.
   *
   * <p>Captured structured attributes may contain sensitive information. Configure included and
   * excluded patterns to limit the data exported as log attributes.
   */
  public void setStructuredAttributes(@Nullable IncludeExclude structuredAttributes) {
    this.structuredAttributes = structuredAttributes;
  }

  /**
   * Configures the comma-separated structured attribute key patterns that will be copied to logs.
   *
   * <p>This setter backs the {@code structuredAttributesIncluded} element in {@code logback.xml}.
   * It is ignored when a non-empty selector is configured with {@link
   * #setStructuredAttributes(IncludeExclude)}.
   *
   * <p>Keys and patterns are matched case-sensitively. {@code ?} matches any single character and
   * {@code *} matches any number of characters, including none, so {@code *} captures all
   * structured attributes. Excluded patterns take precedence over included patterns. Absent or
   * empty pattern settings capture all structured attributes.
   */
  public void setStructuredAttributesIncluded(@Nullable String structuredAttributesIncluded) {
    this.structuredAttributesIncluded = structuredAttributesIncluded;
  }

  /**
   * Configures the comma-separated structured attribute key patterns that will not be copied to
   * logs.
   *
   * <p>This setter backs the {@code structuredAttributesExcluded} element in {@code logback.xml}.
   * It is ignored when a non-empty selector is configured with {@link
   * #setStructuredAttributes(IncludeExclude)}.
   *
   * <p>Keys and patterns are matched case-sensitively. {@code ?} matches any single character and
   * {@code *} matches any number of characters, including none. Excluded patterns take precedence
   * over included patterns, so configuring only excluded patterns captures every structured
   * attribute that they do not exclude. Excluding {@code *} captures none. Absent or empty pattern
   * settings capture all structured attributes.
   */
  public void setStructuredAttributesExcluded(@Nullable String structuredAttributesExcluded) {
    this.structuredAttributesExcluded = structuredAttributesExcluded;
  }

  /**
   * Sets whether the logger context properties should be set to logs.
   *
   * @param captureLoggerContext To enable or disable capturing logger context properties
   * @deprecated Use {@link #setLoggerContextAttributesIncluded(String)} and {@link
   *     #setLoggerContextAttributesExcluded(String)}, or {@link
   *     #setLoggerContextAttributes(IncludeExclude)}, which select logger context property keys by
   *     glob pattern. May be removed in the next minor release.
   */
  @Deprecated // may be removed in the next minor release
  public void setCaptureLoggerContext(boolean captureLoggerContext) {
    this.captureLoggerContext = captureLoggerContext;
  }

  /**
   * Configures the logger context properties that will be copied to logs.
   *
   * <p>Logger context property keys and selector patterns are matched case-sensitively. {@code ?}
   * matches any single character and {@code *} matches any number of characters, including none, so
   * {@code *} captures all logger context properties. Excluded patterns take precedence over
   * included patterns, so a selector with only excluded patterns captures every logger context
   * property that it does not exclude.
   *
   * <p>A {@code null} or empty selector leaves this appender without a programmatic selector, in
   * which case the logger context properties are selected by {@link
   * #setLoggerContextAttributesIncluded(String)} and {@link
   * #setLoggerContextAttributesExcluded(String)}, and then by the deprecated {@link
   * #setCaptureLoggerContext(boolean)}. No logger context properties are captured when all of these
   * are absent or empty.
   *
   * <p>Captured logger context properties may contain sensitive information. Configure included and
   * excluded patterns to limit the data exported as log attributes.
   */
  public void setLoggerContextAttributes(@Nullable IncludeExclude loggerContextAttributes) {
    this.loggerContextAttributes = loggerContextAttributes;
  }

  /**
   * Configures the comma-separated logger context property key patterns that will be copied to
   * logs.
   *
   * <p>This setter backs the {@code loggerContextAttributesIncluded} element in {@code
   * logback.xml}. It is ignored when a non-empty selector is configured with {@link
   * #setLoggerContextAttributes(IncludeExclude)}, and it takes precedence over the deprecated
   * {@link #setCaptureLoggerContext(boolean)}.
   *
   * <p>Logger context property keys and patterns are matched case-sensitively. {@code ?} matches
   * any single character and {@code *} matches any number of characters, including none, so {@code
   * *} captures all logger context properties. Excluded patterns take precedence over included
   * patterns.
   *
   * <p>When both pattern settings are absent or empty, falls back to the deprecated {@link
   * #setCaptureLoggerContext(boolean)} setting. No logger context properties are captured if that
   * setting is also absent or {@code false}.
   */
  public void setLoggerContextAttributesIncluded(@Nullable String loggerContextAttributesIncluded) {
    this.loggerContextAttributesIncluded = loggerContextAttributesIncluded;
  }

  /**
   * Configures the comma-separated logger context property key patterns that will not be copied to
   * logs.
   *
   * <p>This setter backs the {@code loggerContextAttributesExcluded} element in {@code
   * logback.xml}. It is ignored when a non-empty selector is configured with {@link
   * #setLoggerContextAttributes(IncludeExclude)}, and it takes precedence over the deprecated
   * {@link #setCaptureLoggerContext(boolean)}.
   *
   * <p>Logger context property keys and patterns are matched case-sensitively. {@code ?} matches
   * any single character and {@code *} matches any number of characters, including none. Excluded
   * patterns take precedence over included patterns, so configuring only excluded patterns captures
   * every logger context property that they do not exclude.
   *
   * <p>When both pattern settings are absent or empty, falls back to the deprecated {@link
   * #setCaptureLoggerContext(boolean)} setting. No logger context properties are captured if that
   * setting is also absent or {@code false}.
   */
  public void setLoggerContextAttributesExcluded(@Nullable String loggerContextAttributesExcluded) {
    this.loggerContextAttributesExcluded = loggerContextAttributesExcluded;
  }

  /**
   * Sets whether the message template should be captured in logs if arguments are provided.
   *
   * @param captureTemplate whether the message template should be captured in logs if arguments are
   *     provided
   */
  public void setCaptureTemplate(boolean captureTemplate) {
    this.captureTemplate = captureTemplate;
  }

  /**
   * Sets whether the arguments should be set to logs.
   *
   * @param captureArguments To enable or disable capturing logger arguments
   */
  public void setCaptureArguments(boolean captureArguments) {
    this.captureArguments = captureArguments;
  }

  /**
   * Configures the {@link MDC} attributes that will be copied to logs.
   *
   * <p>MDC keys and selector patterns are matched case-sensitively. {@code ?} matches any single
   * character and {@code *} matches any number of characters, including none, so {@code *} captures
   * all MDC attributes. Excluded patterns take precedence over included patterns, so a selector
   * with only excluded patterns captures every MDC attribute that it does not exclude.
   *
   * <p>A {@code null} or empty selector leaves this appender without a programmatic selector, in
   * which case the MDC attributes are selected by {@link #setMdcAttributesIncluded(String)} and
   * {@link #setMdcAttributesExcluded(String)}, or, when those are absent or empty too, by the
   * deprecated {@link #setCaptureMdcAttributes(String)}. No MDC attributes are captured when all of
   * these are absent or empty. Only a non-empty selector configured with this method takes
   * precedence over the other settings.
   *
   * <p>Captured MDC attributes may contain sensitive information. Configure included and excluded
   * patterns to limit the data exported as log attributes.
   */
  public void setMdcAttributes(@Nullable IncludeExclude mdcAttributes) {
    this.mdcAttributes = mdcAttributes == null || mdcAttributes.isEmpty() ? null : mdcAttributes;
  }

  /**
   * Configures the comma-separated {@link MDC} key patterns that will be copied to logs.
   *
   * <p>This setter backs the {@code mdcAttributesIncluded} element in {@code logback.xml}. It is
   * ignored when a non-empty selector is configured with {@link #setMdcAttributes(IncludeExclude)},
   * and it takes precedence over the deprecated {@link #setCaptureMdcAttributes(String)}.
   *
   * <p>MDC keys and patterns are matched case-sensitively. {@code ?} matches any single character
   * and {@code *} matches any number of characters, including none, so {@code *} captures all MDC
   * attributes. Excluded patterns take precedence over included patterns.
   *
   * <p>When both pattern settings are absent or empty, falls back to the deprecated {@link
   * #setCaptureMdcAttributes(String)} setting. No MDC attributes are captured if that setting is also
   * absent or empty.
   */
  public void setMdcAttributesIncluded(@Nullable String mdcAttributesIncluded) {
    this.mdcAttributesIncluded = mdcAttributesIncluded;
  }

  /**
   * Configures the comma-separated {@link MDC} key patterns that will not be copied to logs.
   *
   * <p>This setter backs the {@code mdcAttributesExcluded} element in {@code logback.xml}. It is
   * ignored when a non-empty selector is configured with {@link #setMdcAttributes(IncludeExclude)},
   * and it takes precedence over the deprecated {@link #setCaptureMdcAttributes(String)}.
   *
   * <p>MDC keys and patterns are matched case-sensitively. {@code ?} matches any single character
   * and {@code *} matches any number of characters, including none. Excluded patterns take
   * precedence over included patterns, so configuring only excluded patterns captures every MDC
   * attribute that they do not exclude.
   *
   * <p>When both pattern settings are absent or empty, falls back to the deprecated {@link
   * #setCaptureMdcAttributes(String)} setting. No MDC attributes are captured if that setting is also
   * absent or empty.
   */
  public void setMdcAttributesExcluded(@Nullable String mdcAttributesExcluded) {
    this.mdcAttributesExcluded = mdcAttributesExcluded;
  }

  /**
   * Configures the comma-separated {@link MDC} keys that will be copied to logs.
   *
   * <p>Keys are matched by exact, case-sensitive equality, except that the single value {@code *}
   * captures all MDC attributes. This setting is ignored when a non-empty selector is configured
   * with {@link #setMdcAttributes(IncludeExclude)}, {@link #setMdcAttributesIncluded(String)} or
   * {@link #setMdcAttributesExcluded(String)}.
   *
   * @deprecated Use {@link #setMdcAttributesIncluded(String)} and {@link
   *     #setMdcAttributesExcluded(String)}, or {@link #setMdcAttributes(IncludeExclude)}, which
   *     select MDC keys by glob pattern. May be removed in the next minor release.
   */
  @Deprecated // may be removed in the next minor release
  public void setCaptureMdcAttributes(@Nullable String captureMdcAttributes) {
    this.captureMdcAttributes = captureMdcAttributes;
  }

  /**
   * Log telemetry is emitted after the initialization of the OpenTelemetry Logback appender with an
   * {@link OpenTelemetry} object. This setting allows you to modify the size of the cache used to
   * replay the first logs.
   */
  public void setNumLogsCapturedBeforeOtelInstall(int size) {
    this.numLogsCapturedBeforeOtelInstall = size;
  }

  /**
   * Configures the {@link OpenTelemetry} used to append logs. This MUST be called for the appender
   * to function. See {@link #install(OpenTelemetry)} for simple installation option.
   */
  public void setOpenTelemetry(OpenTelemetry openTelemetry) {
    checkAsyncAppenderConfiguration();
    List<LoggingEventToReplay> eventsToReplay = new ArrayList<>();
    Lock writeLock = lock.writeLock();
    writeLock.lock();
    try {
      // minimize scope of write lock
      this.openTelemetry = openTelemetry;
      // tests set openTelemetry to null, ignore it
      if (openTelemetry != null) {
        this.eventsToReplay.drainTo(eventsToReplay);
      }
    } finally {
      writeLock.unlock();
    }
    // now emit
    for (LoggingEventToReplay eventToReplay : eventsToReplay) {
      emit(openTelemetry, eventToReplay);
    }
  }

  private void resetAppenderForTest() {
    Lock writeLock = lock.writeLock();
    writeLock.lock();
    try {
      openTelemetry = null;
      eventsToReplay.clear();
      replayLimitWarningLogged.set(false);
    } finally {
      writeLock.unlock();
    }
  }

  private void emit(OpenTelemetry openTelemetry, ILoggingEvent event) {
    mapper.emit(openTelemetry.getLogsBridge(), event, -1);
  }
}
