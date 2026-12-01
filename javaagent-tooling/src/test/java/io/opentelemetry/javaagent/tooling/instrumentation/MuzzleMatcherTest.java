/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.instrumentation;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonMap;
import static java.util.logging.Level.FINE;
import static java.util.logging.Level.WARNING;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.tooling.TransformSafeLogger;
import io.opentelemetry.javaagent.tooling.muzzle.InstrumentationModuleMuzzle;
import io.opentelemetry.javaagent.tooling.muzzle.VirtualFieldMappingsBuilder;
import io.opentelemetry.javaagent.tooling.muzzle.references.ClassRef;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import net.bytebuddy.description.type.TypeDescription;
import org.junit.jupiter.api.Test;

class MuzzleMatcherTest {

  @Test
  void debugLogsMismatchesAtFineAndCachesRejection() {
    Logger logger = Logger.getLogger(MuzzleMatcher.class.getName());
    Level previousLevel = logger.getLevel();
    String previousDebug = System.getProperty("otel.javaagent.debug");
    List<LogRecord> records = new ArrayList<>();
    Handler handler =
        new Handler() {
          @Override
          public void publish(LogRecord record) {
            records.add(record);
          }

          @Override
          public void flush() {}

          @Override
          public void close() {}
        };
    logger.addHandler(handler);
    try {
      System.setProperty("otel.javaagent.debug", "true");
      logger.setLevel(WARNING);
      ClassLoader loader = getClass().getClassLoader();
      MuzzleMatcher quietMatcher = matcher();
      assertThat(
              quietMatcher.matches(
                  TypeDescription.ForLoadedType.of(Object.class), loader, null, null, null))
          .isFalse();
      assertThat(records).isEmpty();

      logger.setLevel(FINE);
      MuzzleMatcher matcher = matcher();
      assertThat(
              matcher.matches(
                  TypeDescription.ForLoadedType.of(Object.class), loader, null, null, null))
          .isFalse();
      assertThat(
              matcher.matches(
                  TypeDescription.ForLoadedType.of(Object.class), loader, null, null, null))
          .isFalse();
      assertThat(records)
          .hasSize(2)
          .allSatisfy(record -> assertThat(record.getLevel()).isEqualTo(FINE));
      assertThat(MessageFormat.format(records.get(0).getMessage(), records.get(0).getParameters()))
          .contains(
              "Instrumentation skipped",
              "test-module",
              TestModule.class.getName(),
              loader.toString());
      assertThat(MessageFormat.format(records.get(1).getMessage(), records.get(1).getParameters()))
          .contains("TestAdvice:42", "Missing class missing.library.Type");
    } finally {
      logger.removeHandler(handler);
      logger.setLevel(previousLevel);
      if (previousDebug == null) {
        System.clearProperty("otel.javaagent.debug");
      } else {
        System.setProperty("otel.javaagent.debug", previousDebug);
      }
    }
  }

  private static MuzzleMatcher matcher() {
    return new MuzzleMatcher(
        TransformSafeLogger.getLogger(MuzzleMatcherTest.class),
        new TestModule(),
        UnaryOperator.identity());
  }

  private static class TestModule extends InstrumentationModule
      implements InstrumentationModuleMuzzle {
    TestModule() {
      super("test-module");
    }

    @Override
    public List<TypeInstrumentation> typeInstrumentations() {
      return emptyList();
    }

    @Override
    public Map<String, ClassRef> getMuzzleReferences() {
      return singletonMap(
          "missing.library.Type",
          ClassRef.builder("missing.library.Type").addSource("TestAdvice", 42).build());
    }

    @Override
    public void registerMuzzleVirtualFields(VirtualFieldMappingsBuilder builder) {}

    @Override
    public List<String> getMuzzleHelperClassNames() {
      return emptyList();
    }
  }
}
