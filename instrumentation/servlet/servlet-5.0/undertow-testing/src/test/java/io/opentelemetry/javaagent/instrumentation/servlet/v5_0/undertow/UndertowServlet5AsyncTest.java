/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.undertow;

import io.opentelemetry.instrumentation.servlet.v5_0.TestServlet5;
import jakarta.servlet.Servlet;

/**
 * Undertow owns the server span and nothing extracts the body when it ends, so only the body read
 * before the servlet returns is captured for async requests, late reads are not supported.
 */
class UndertowServlet5AsyncTest extends UndertowServlet5Test {

  @Override
  public Class<? extends Servlet> servlet() {
    return TestServlet5.Async.class;
  }

  @Override
  public boolean errorEndpointUsesSendError() {
    return false;
  }
}
