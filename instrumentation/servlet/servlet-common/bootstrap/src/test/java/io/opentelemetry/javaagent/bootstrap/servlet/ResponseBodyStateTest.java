/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import static io.opentelemetry.javaagent.bootstrap.servlet.ResponseBodyState.UNKNOWN_LENGTH;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class ResponseBodyStateTest {

  @Test
  void nativeDeclarationWithoutWrapperDeclarationUsesEffectiveLength() {
    ResponseBodyState state = new ResponseBodyState(body -> true);
    assertThat(state.getInjectionLength(-1)).isEqualTo(-1);
    assertThat(state.getInjectionLength(100)).isEqualTo(100);
    AtomicLong length = new AtomicLong(UNKNOWN_LENGTH);
    state.setEffectiveLengthReader(() -> {
      assertThat(Thread.holdsLock(state)).isFalse();
      return length.get();
    });
    assertThat(state.getInjectionLength(-1)).isEqualTo(-1);
    assertThat(state.getInjectionLength(100)).isEqualTo(100);
    length.set(-1);
    assertThat(state.getInjectionLength(-1)).isEqualTo(-1);
    length.set(100);
    assertThat(state.getInjectionLength(-1)).isEqualTo(100);
    assertThat(state.adjustLength(100, 120, () -> length.set(120))).isTrue();
    state.discard(false, false, false, false, length::set);
    assertThat(length).hasValue(100);
    assertThat(state.getInjectionLength(-1)).isEqualTo(100);
  }

  @Test
  void redispatchedWrapperUsesEffectiveLengthOnlyAfterADeclaration() {
    ResponseBodyState state = new ResponseBodyState(body -> true);
    assertThat(state.getInjectionLength(-1)).isEqualTo(-1);
    state.recordWrapperLength();
    assertThat(state.getInjectionLength(-1)).isEqualTo(UNKNOWN_LENGTH);
    assertThat(state.getInjectionLength(100)).isEqualTo(100);
    state.setEffectiveLengthReader(() -> {
      assertThat(Thread.holdsLock(state)).isFalse();
      return 100;
    });
    assertThat(state.getInjectionLength(-1)).isEqualTo(100);
    assertThat(state.getInjectionLength(200)).isEqualTo(100);
    state.setEffectiveLengthReader(() -> -1);
    assertThat(state.getInjectionLength(-1)).isEqualTo(-1);
    assertThat(state.getInjectionLength(100)).isEqualTo(-1);
  }

  @Test
  void ignoredDeclarationDoesNotReplaceOuterLength() {
    ResponseBodyState state = new ResponseBodyState(body -> true);
    AtomicLong length = new AtomicLong(40);
    state.setEffectiveLengthReader(() -> {
      assertThat(Thread.holdsLock(state)).isFalse();
      return length.get();
    });

    assertThat(state.getInjectionLength(100)).isEqualTo(40);
    assertThat(state.adjustLength(40, 60, () -> {})).isFalse();
    assertThat(state.hasOwnedLength()).isFalse();
    assertThat(state.adjustLength(40, 60, () -> length.set(60))).isTrue();
    state.discard(false, false, false, false, length::set);
    assertThat(length).hasValue(40);
  }

  @Test
  void restoresOwnedLengthOutsideMonitorWithReentrantAdvice() {
    ResponseBodyState state = new ResponseBodyState(body -> true);
    AtomicLong length = new AtomicLong(100);
    state.setEffectiveLengthReader(() -> {
      assertThat(Thread.holdsLock(state)).isFalse();
      return length.get();
    });
    assertThat(state.adjustLength(100, 120, () -> length.set(120))).isTrue();

    state.discard(
        false,
        false,
        false,
        false,
        original -> {
          assertThat(Thread.holdsLock(state)).isFalse();
          length.set(original);
          state.applicationSetLength(original);
        });

    assertThat(length).hasValue(100);
    assertThat(state.hasOwnedLength()).isFalse();
  }

  @Test
  void refusedRestorationRetainsOwnershipUntilApplicationRedeclaresLength() {
    ResponseBodyState state = new ResponseBodyState(body -> true);
    AtomicLong length = new AtomicLong(100);
    state.setEffectiveLengthReader(() -> {
      assertThat(Thread.holdsLock(state)).isFalse();
      return length.get();
    });
    assertThat(state.adjustLength(100, 120, () -> length.set(120))).isTrue();

    state.discard(
        false,
        false,
        false,
        false,
        original -> {
          assertThat(Thread.holdsLock(state)).isFalse();
          state.applicationSetLength(original);
        });

    assertThat(length).hasValue(120);
    assertThat(state.hasOwnedLength()).isTrue();
    state.applicationSetLength(120);
    state.discard(false, false, false, false, original -> length.set(original));
    assertThat(length).hasValue(120);
    assertThat(state.hasOwnedLength()).isFalse();
  }
}
