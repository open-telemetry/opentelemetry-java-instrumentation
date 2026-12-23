/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.undertow;

import io.opentelemetry.instrumentation.servlet.v5_0.TestServlet5;
import jakarta.servlet.Servlet;

class UndertowServlet5SyncTest extends UndertowServlet5Test {

  @Override
  public Class<? extends Servlet> servlet() {
    return TestServlet5.Sync.class;
  }
}
