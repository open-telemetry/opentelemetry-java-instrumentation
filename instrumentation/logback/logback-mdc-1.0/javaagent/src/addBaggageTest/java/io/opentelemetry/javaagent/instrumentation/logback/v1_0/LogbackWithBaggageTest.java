/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.logback.v1_0;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.opentelemetry.api.baggage.Baggage;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.logback.mdc.v1_0.AbstractLogbackTest;
import io.opentelemetry.instrumentation.logback.mdc.v1_0.OpenTelemetryAppender;
import io.opentelemetry.instrumentation.logback.mdc.v1_0.internal.MdcContext;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

class LogbackWithBaggageTest extends AbstractLogbackTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Override
  public InstrumentationExtension getInstrumentationExtension() {
    return testing;
  }

  @Override
  protected boolean expectBaggage() {
    return true;
  }

  @Test
  void preservesApplicationMdcWithLibraryAppender() {
    Logger logger = (Logger) LoggerFactory.getLogger("combined-mdc-test");
    logger.setAdditive(false);
    ListAppender<ILoggingEvent> sink = new ListAppender<>();
    sink.start();
    OpenTelemetryAppender appender = new OpenTelemetryAppender();
    appender.setContext(logger.getLoggerContext());
    appender.setAddBaggage(true);
    appender.addAppender(sink);
    appender.start();
    logger.addAppender(appender);
    MDC.put("trace_id", "application-trace");
    MDC.put("baggage.existing", "application-value");
    try (Scope ignored =
        Baggage.builder()
            .put("existing", "from-baggage")
            .put("new", "new-value")
            .build()
            .makeCurrent()) {
      logger.info("message");
      sink.list.get(0).prepareForDeferredProcessing();
    } finally {
      MDC.clear();
      logger.detachAndStopAllAppenders();
      sink.stop();
    }

    Map<String, String> eventMdc = sink.list.get(0).getMDCPropertyMap();
    assertThat(eventMdc)
        .containsEntry("trace_id", "application-trace")
        .containsEntry("baggage.existing", "application-value")
        .containsEntry("baggage.new", "new-value");
    assertThat(MdcContext.getApplicationMdc(eventMdc))
        .containsOnlyKeys("trace_id", "baggage.existing");
  }
}
