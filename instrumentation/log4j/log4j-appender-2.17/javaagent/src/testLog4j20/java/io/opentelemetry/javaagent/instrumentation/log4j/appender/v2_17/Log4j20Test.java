/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.appender.v2_17;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.logs.Severity;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.common.InstrumentationScopeInfo;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class Log4j20Test {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @Test
  void capturesLogFromLog4jCore() {
    assertThat(LogManager.class.getPackage().getImplementationVersion()).isEqualTo("2.0");
    assertThat(LogManager.getContext(false)).isInstanceOf(LoggerContext.class);
    assertThat(LoggerContext.class.getPackage().getImplementationVersion()).isEqualTo("2.0");
    Logger logger = LogManager.getLogger("log4j-2.0-test");

    logger.error("Log4j version {}", "2.0");

    testing.waitAndAssertLogRecords(
        log ->
            log.hasBody("Log4j version 2.0")
                .hasSeverity(Severity.ERROR)
                .hasSeverityText("ERROR")
                .hasInstrumentationScope(
                    InstrumentationScopeInfo.builder("log4j-2.0-test").build()));
  }
}
