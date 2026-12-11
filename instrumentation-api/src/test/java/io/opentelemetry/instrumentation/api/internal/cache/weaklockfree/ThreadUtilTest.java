/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.internal.cache.weaklockfree;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

class ThreadUtilTest {

  @Test
  @EnabledForJreRange(min = JRE.JAVA_21)
  void isVirtualThread() throws Exception {
    assertThat(ThreadUtil.isVirtualThread(new Thread())).isFalse();
    Method ofVirtual = Thread.class.getMethod("ofVirtual");
    Object builder = ofVirtual.invoke(null);
    Thread thread =
        (Thread)
            ofVirtual
                .getReturnType()
                .getMethod("unstarted", Runnable.class)
                .invoke(builder, (Runnable) () -> {});
    assertThat(ThreadUtil.isVirtualThread(thread)).isTrue();
  }
}
