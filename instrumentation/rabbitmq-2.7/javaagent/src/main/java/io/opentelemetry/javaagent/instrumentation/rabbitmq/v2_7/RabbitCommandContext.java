/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rabbitmq.v2_7;

import io.opentelemetry.context.Context;

public final class RabbitCommandContext {

  private static final ThreadLocal<Context> currentRabbitContext = new ThreadLocal<>();

  public static ThreadLocal<Context> currentRabbitContext() {
    return currentRabbitContext;
  }

  private RabbitCommandContext() {}
}
