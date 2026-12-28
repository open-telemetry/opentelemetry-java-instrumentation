/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package jvmbootstraptest;

import io.opentelemetry.javaagent.tooling.LoggingCustomizer;

// installed as an extension by EarlyAgentLoggingTest; fails before initializing logging, at the
// stage named by the test.logging-customizer.fail-in system property
public final class FailingLoggingCustomizer implements LoggingCustomizer {

  public FailingLoggingCustomizer() {
    failIf("discovery");
  }

  @Override
  public String name() {
    return "failing";
  }

  @Override
  public void init() {
    failIf("init");
  }

  @Override
  public void onStartupSuccess() {}

  @Override
  @SuppressWarnings("SystemOut")
  public void onStartupFailure(Throwable throwable) {
    throwable.printStackTrace();
  }

  private static void failIf(String stage) {
    if (stage.equals(System.getProperty("test.logging-customizer.fail-in"))) {
      throw new IllegalStateException("logging customizer failed in " + stage);
    }
  }
}
