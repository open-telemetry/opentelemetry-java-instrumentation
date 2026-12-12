/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.javaagent.bootstrap.InternalLogger.Level;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class BufferingLoggerFactoryTest {

  private static final int THREADS = 4;
  private static final int RECORDS_PER_THREAD = 5_000;

  @Test
  void replaysBufferedRecordsInOrder() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(100);
    factory.create("a").log(Level.INFO, "one", null);
    factory.create("b").log(Level.WARN, "two", null);
    factory.create("a").log(Level.ERROR, "three", null);

    RecordingFactory target = new RecordingFactory(Level.TRACE);
    assertThat(factory.claim()).isTrue();
    factory.drainTo(target);

    assertThat(target.messages()).containsExactly("a INFO one", "b WARN two", "a ERROR three");
  }

  @Test
  void filtersByTargetLevelOnReplay() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(100);
    InternalLogger logger = factory.create("a");
    // the target level is unknown before initialization
    assertThat(logger.isLoggable(Level.TRACE)).isTrue();
    logger.log(Level.DEBUG, "debug", null);
    logger.log(Level.INFO, "info", null);

    RecordingFactory target = new RecordingFactory(Level.INFO);
    factory.claim();
    factory.drainTo(target);

    assertThat(target.messages()).containsExactly("a INFO info");
    assertThat(logger.isLoggable(Level.DEBUG)).isFalse();
  }

  @Test
  void loggerObtainedBeforeInitializationLogsToTarget() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(100);
    // PatchLogger holds on to the InternalLogger it was created with, like a static final logger
    PatchLogger patchLogger = new PatchLogger(factory.create("early"));

    RecordingFactory target = new RecordingFactory(Level.TRACE);
    factory.claim();
    factory.drainTo(target);
    patchLogger.warning("after init");

    assertThat(target.messages()).containsExactly("early WARN after init");
  }

  @Test
  void createAfterInitializationReturnsTargetLogger() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(100);
    RecordingFactory target = new RecordingFactory(Level.TRACE);
    factory.claim();
    factory.drainTo(target);

    assertThat(factory.create("late")).isInstanceOf(RecordingLogger.class);
  }

  @Test
  void dropsRecordsOverLimitAndReportsCount() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(2);
    InternalLogger logger = factory.create("a");
    logger.log(Level.INFO, "one", null);
    logger.log(Level.INFO, "two", null);
    logger.log(Level.INFO, "three", null);
    logger.log(Level.INFO, "four", null);

    RecordingFactory target = new RecordingFactory(Level.TRACE);
    factory.claim();
    factory.drainTo(target);

    assertThat(target.messages())
        .containsExactly(
            "a INFO one",
            "a INFO two",
            InternalLogger.class.getName()
                + " WARN Dropped 2 log records emitted before logging was initialized (buffer"
                + " limit 2)");
  }

  @Test
  void doesNotReportDroppedRecordsWhenWarnIsDisabled() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(1);
    InternalLogger logger = factory.create("a");
    logger.log(Level.ERROR, "kept", null);
    logger.log(Level.ERROR, "dropped", null);

    RecordingFactory target = new RecordingFactory(Level.ERROR);
    factory.claim();
    factory.drainTo(target);

    assertThat(target.messages()).containsExactly("a ERROR kept");
  }

  @Test
  void keepsDroppedCountForDumpWhenReportingItFails() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(1);
    InternalLogger logger = factory.create("a");
    logger.log(Level.ERROR, "kept", null);
    logger.log(Level.ERROR, "dropped", null);

    RecordingFactory target =
        new RecordingFactory(
            Level.TRACE,
            message -> {
              if (message.contains("Dropped")) {
                throw new IllegalStateException("broken logger");
              }
            });
    factory.claim();
    assertThatThrownBy(() -> factory.drainTo(target)).isInstanceOf(IllegalStateException.class);

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    factory.dumpTo(new PrintStream(out, true), new RecordingFactory(Level.TRACE));

    assertThat(target.messages()).containsExactly("a ERROR kept");
    assertThat(new String(out.toByteArray(), UTF_8))
        .contains("Dropped 1 log records emitted before logging was initialized (buffer limit 1)");
  }

  @Test
  @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
  void handoffFinishesWhenReplayKeepsRefillingTheBuffer() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(3);
    InternalLogger early = factory.create("early");
    early.log(Level.INFO, "0", null);

    // every replayed record logs another one, like something that never stops logging
    AtomicInteger next = new AtomicInteger(1);
    RecordingFactory target =
        new RecordingFactory(
            Level.TRACE,
            message -> {
              if (message.startsWith("early ")) {
                early.log(Level.INFO, Integer.toString(next.getAndIncrement()), null);
              }
            });
    factory.claim();
    factory.drainTo(target);

    assertThat(target.messages())
        .containsExactly(
            "early INFO 0",
            "early INFO 1",
            "early INFO 2",
            InternalLogger.class.getName()
                + " WARN Dropped 1 log records emitted before logging was initialized (buffer"
                + " limit 3)");
  }

  @Test
  void claimSucceedsOnce() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(100);
    assertThat(factory.claim()).isTrue();
    assertThat(factory.claim()).isFalse();
  }

  @Test
  void keepsOrderWhenReplayLogsAgain() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(100);
    InternalLogger early = factory.create("early");
    early.log(Level.INFO, "first", null);
    early.log(Level.INFO, "second", null);

    // the selected logger logs through an early logger while replaying, e.g. because replaying
    // loads a class that logs
    AtomicBoolean reentered = new AtomicBoolean();
    RecordingFactory target =
        new RecordingFactory(
            Level.TRACE,
            message -> {
              if (message.equals("early INFO first") && reentered.compareAndSet(false, true)) {
                early.log(Level.INFO, "during replay", null);
              }
            });
    factory.claim();
    factory.drainTo(target);

    assertThat(target.messages())
        .containsExactly("early INFO first", "early INFO second", "early INFO during replay");
  }

  @Test
  void throwingTargetDoesNotLeaveRecordsStuck() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(100);
    InternalLogger early = factory.create("early");
    early.log(Level.INFO, "boom", null);
    early.log(Level.INFO, "lost", null);

    RecordingFactory target =
        new RecordingFactory(
            Level.TRACE,
            message -> {
              if (message.endsWith("boom")) {
                throw new IllegalStateException("broken logger");
              }
            });
    factory.claim();
    assertThatThrownBy(() -> factory.drainTo(target)).isInstanceOf(IllegalStateException.class);

    early.log(Level.INFO, "after failure", null);
    assertThat(target.messages()).containsExactly("early INFO after failure");
  }

  @Test
  void dumpPrintsWhatTheSelectedLoggerDidNotGetWhenReplayFails() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(100);
    InternalLogger early = factory.create("a");
    early.log(Level.WARN, "delivered", null);
    early.log(Level.ERROR, "boom", null);
    early.log(Level.WARN, "pending", null);

    RecordingFactory target =
        new RecordingFactory(
            Level.TRACE,
            message -> {
              if (message.endsWith("boom")) {
                throw new IllegalStateException("broken logger");
              }
            });
    factory.claim();
    assertThatThrownBy(() -> factory.drainTo(target)).isInstanceOf(IllegalStateException.class);

    early.log(Level.WARN, "after failure", null);
    RecordingFactory fallback = new RecordingFactory(Level.TRACE);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    factory.dumpTo(new PrintStream(out, true), fallback);

    assertThat(target.messages()).containsExactly("a WARN delivered", "a WARN after failure");
    assertThat(new String(out.toByteArray(), UTF_8))
        .contains("[otel.javaagent] ERROR a - boom")
        .contains("[otel.javaagent] WARN a - pending")
        .doesNotContain("delivered")
        .doesNotContain("after failure");

    ByteArrayOutputStream second = new ByteArrayOutputStream();
    factory.dumpTo(new PrintStream(second, true), fallback);
    assertThat(new String(second.toByteArray(), UTF_8)).isEmpty();
    assertThat(fallback.messages()).isEmpty();
  }

  @Test
  void dumpPrintsWarningsAndErrorsBeforeInitialization() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(100);
    InternalLogger logger = factory.create("a");
    logger.log(Level.INFO, "info", null);
    logger.log(Level.WARN, "warn", null);
    logger.log(Level.ERROR, "error", new IllegalStateException("cause"));

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    factory.dumpTo(new PrintStream(out, true), new RecordingFactory(Level.TRACE));

    String printed = new String(out.toByteArray(), UTF_8);
    assertThat(printed)
        .contains("[otel.javaagent] WARN a - warn")
        .contains("[otel.javaagent] ERROR a - error")
        .contains("java.lang.IllegalStateException: cause")
        .doesNotContain("info");
  }

  @Test
  void dumpSendsLaterRecordsToFallback() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(100);
    InternalLogger logger = factory.create("a");
    logger.log(Level.WARN, "before dump", null);

    RecordingFactory fallback = new RecordingFactory(Level.TRACE);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    factory.dumpTo(new PrintStream(out, true), fallback);
    logger.log(Level.WARN, "after dump", null);

    assertThat(new String(out.toByteArray(), UTF_8))
        .contains("[otel.javaagent] WARN a - before dump")
        .doesNotContain("after dump");
    assertThat(fallback.messages()).containsExactly("a WARN after dump");
    // the dump decided where logs go, so a logging implementation can't be selected afterwards
    assertThat(factory.claim()).isFalse();
  }

  @Test
  void dumpReportsDroppedRecords() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(1);
    InternalLogger logger = factory.create("a");
    logger.log(Level.INFO, "fills the buffer", null);
    logger.log(Level.ERROR, "dropped", null);

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    factory.dumpTo(new PrintStream(out, true), new RecordingFactory(Level.TRACE));

    assertThat(new String(out.toByteArray(), UTF_8))
        .contains("Dropped 1 log records emitted before logging was initialized (buffer limit 1)")
        .doesNotContain("fills the buffer");
  }

  @Test
  void dumpDoesNothingAfterInitialization() {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(100);
    factory.create("a").log(Level.ERROR, "error", null);
    factory.claim();
    factory.drainTo(new RecordingFactory(Level.TRACE));

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    factory.dumpTo(new PrintStream(out, true), new RecordingFactory(Level.TRACE));

    assertThat(new String(out.toByteArray(), UTF_8)).isEmpty();
  }

  @Test
  void noRecordsLostWhenLoggingConcurrentlyWithInitialization() throws Exception {
    // the race is between a writer seeing "not initialized yet" and taking the buffer lock, so
    // repeat to make hitting it likely
    for (int round = 0; round < 20; round++) {
      logConcurrentlyWithInitialization();
    }
  }

  @Test
  void noRecordsLostWhenLoggingConcurrentlyWithDump() throws Exception {
    for (int round = 0; round < 20; round++) {
      logConcurrentlyWithDump();
    }
  }

  private static void logConcurrentlyWithInitialization() throws Exception {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(THREADS * RECORDS_PER_THREAD);
    RecordingFactory target = new RecordingFactory(Level.TRACE);
    CountDownLatch writing = new CountDownLatch(THREADS);
    List<Thread> writers = startWriters(factory, Level.INFO, writing);

    // initialize only once every writer is busy, so initialization overlaps with logging
    writing.await();
    factory.claim();
    factory.drainTo(target);
    for (Thread writer : writers) {
      writer.join();
    }

    assertEachThreadLoggedEverythingInOrder(target.messages(), Level.INFO);
  }

  private static void logConcurrentlyWithDump() throws Exception {
    BufferingLoggerFactory factory = new BufferingLoggerFactory(THREADS * RECORDS_PER_THREAD);
    // anything logged before the dump must be printed, so the fallback only gets records that
    // writers log after it, never ones replayed from the buffer
    List<String> replayedIntoFallback = Collections.synchronizedList(new ArrayList<>());
    RecordingFactory fallback =
        new RecordingFactory(
            Level.TRACE,
            message -> {
              if (!message.startsWith(Thread.currentThread().getName() + " ")) {
                replayedIntoFallback.add(message);
              }
            });
    CountDownLatch writing = new CountDownLatch(THREADS);
    List<Thread> writers = startWriters(factory, Level.WARN, writing);

    writing.await();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    factory.dumpTo(new PrintStream(out, true), fallback);
    for (Thread writer : writers) {
      writer.join();
    }

    assertThat(replayedIntoFallback).isEmpty();
    // every record is either in the dump or went to the fallback after it
    List<String> delivered = new ArrayList<>();
    String prefix = "[otel.javaagent] WARN ";
    for (String line : new String(out.toByteArray(), UTF_8).split("\\R")) {
      if (line.startsWith(prefix)) {
        String[] nameAndMessage = line.substring(prefix.length()).split(" - ", 2);
        delivered.add(nameAndMessage[0] + " WARN " + nameAndMessage[1]);
      }
    }
    delivered.addAll(fallback.messages());
    assertEachThreadLoggedEverythingInOrder(delivered, Level.WARN);
  }

  private static List<Thread> startWriters(
      BufferingLoggerFactory factory, Level level, CountDownLatch writing) {
    List<Thread> writers = new ArrayList<>();
    for (int i = 0; i < THREADS; i++) {
      String name = "thread-" + i;
      InternalLogger logger = factory.create(name);
      Thread writer =
          new Thread(
              () -> {
                for (int j = 0; j < RECORDS_PER_THREAD; j++) {
                  logger.log(level, Integer.toString(j), null);
                  if (j == 100) {
                    writing.countDown();
                  }
                }
              },
              name);
      writer.start();
      writers.add(writer);
    }
    return writers;
  }

  private static void assertEachThreadLoggedEverythingInOrder(List<String> messages, Level level) {
    assertThat(messages).hasSize(THREADS * RECORDS_PER_THREAD);
    List<String> expected = new ArrayList<>();
    for (int j = 0; j < RECORDS_PER_THREAD; j++) {
      expected.add(Integer.toString(j));
    }
    for (int i = 0; i < THREADS; i++) {
      String prefix = "thread-" + i + " " + level + " ";
      List<String> ownRecords = new ArrayList<>();
      for (String message : messages) {
        if (message.startsWith(prefix)) {
          ownRecords.add(message.substring(prefix.length()));
        }
      }
      assertThat(ownRecords).isEqualTo(expected);
    }
  }

  private static final class RecordingFactory implements InternalLogger.Factory {

    private final Set<Level> enabledLevels;
    private final Consumer<String> onLog;
    private final List<String> messages = Collections.synchronizedList(new ArrayList<>());

    RecordingFactory(Level minLevel) {
      this(minLevel, message -> {});
    }

    RecordingFactory(Level minLevel, Consumer<String> onLog) {
      // Level is declared from most to least severe
      this.enabledLevels = EnumSet.range(Level.ERROR, minLevel);
      this.onLog = onLog;
    }

    @Override
    public InternalLogger create(String name) {
      return new RecordingLogger(this, name);
    }

    List<String> messages() {
      synchronized (messages) {
        return new ArrayList<>(messages);
      }
    }
  }

  private static final class RecordingLogger implements InternalLogger {

    private final RecordingFactory factory;
    private final String name;

    RecordingLogger(RecordingFactory factory, String name) {
      this.factory = factory;
      this.name = name;
    }

    @Override
    public boolean isLoggable(Level level) {
      return factory.enabledLevels.contains(level);
    }

    @Override
    public void log(Level level, String message, @Nullable Throwable error) {
      String formatted = name + " " + level + " " + message;
      factory.onLog.accept(formatted);
      factory.messages.add(formatted);
    }

    @Override
    public String name() {
      return name;
    }
  }
}
