/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.zio.v2_0;

import io.opentelemetry.instrumentation.annotations.WithSpan;

class AgentScopeProbe {
  @WithSpan("ordinary-agent-scope")
  static void run(Runnable callback) {
    callback.run();
  }

  private AgentScopeProbe() {}
}
