/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rabbitmq.v2_7;

import io.opentelemetry.context.Context;
import javax.annotation.Nullable;

final class RabbitCommandContext {

  private static final ThreadLocal<Context> currentRabbitContext = new ThreadLocal<>();

  @Nullable
  static Context currentRabbitContext() {
    return currentRabbitContext.get();
  }

  static void set(Context context) {
    currentRabbitContext.set(context);
  }

  static void clear() {
    currentRabbitContext.remove();
  }

  private RabbitCommandContext() {}
}
