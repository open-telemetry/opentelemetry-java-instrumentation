/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.v1_0;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.PatternLayout;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import net.logstash.logback.composite.loggingevent.LoggingEventJsonProviders;
import net.logstash.logback.composite.loggingevent.LoggingEventPatternJsonProvider;
import net.logstash.logback.encoder.LoggingEventCompositeJsonEncoder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.LoggerFactory;

class StructuredLayoutTest {
  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void preservesJsonMessageAndRestoresTextInjection() {
    assertThat(System.getProperty("otel.javaagent.testing.additional-library-ignores.enabled"))
        .isEqualTo("true");
    LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
    Logger logger = context.getLogger("structured-pattern-test");
    boolean additive = logger.isAdditive();
    Level level = logger.getLevel();
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    LoggingEventCompositeJsonEncoder encoder = new LoggingEventCompositeJsonEncoder();
    PatternLayout layout = new PatternLayout();
    try {
      LoggingEventPatternJsonProvider provider = new LoggingEventPatternJsonProvider();
      provider.setContext(context);
      provider.setPattern("{\"message\":\"%message\"}");
      LoggingEventJsonProviders providers = new LoggingEventJsonProviders();
      providers.addPattern(provider);
      encoder.setContext(context);
      encoder.setProviders(providers);
      encoder.start();
      layout.setContext(context);
      layout.setPattern("%message");
      layout.start();
      appender.setContext(context);
      appender.start();
      logger.setLevel(Level.INFO);
      logger.setAdditive(false);
      logger.addAppender(appender);
      testing.runWithSpan(
          "test",
          () -> {
            logger.info("hello");
            ILoggingEvent event = appender.list.get(0);
            assertThat(new String(encoder.encode(event), UTF_8).trim())
                .isEqualTo("{\"message\":\"hello\"}");
            assertThat(layout.doLayout(event))
                .contains(Span.current().getSpanContext().getTraceId());
          });
    } finally {
      logger.detachAppender(appender);
      logger.setAdditive(additive);
      logger.setLevel(level);
      appender.stop();
      encoder.stop();
      layout.stop();
    }
  }
}
