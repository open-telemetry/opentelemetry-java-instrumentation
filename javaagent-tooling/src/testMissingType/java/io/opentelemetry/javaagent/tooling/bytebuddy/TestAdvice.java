/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.bytebuddy;

import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;

public class TestAdvice {

  @SuppressWarnings("unused")
  public static class MethodAdvice {

    @AssignReturned.ToReturned
    @Advice.OnMethodExit
    public static boolean returnTrue() {
      return true;
    }
  }
}
