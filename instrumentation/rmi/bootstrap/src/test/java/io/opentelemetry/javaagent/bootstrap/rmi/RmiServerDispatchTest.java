/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.rmi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.opentelemetry.context.Context;
import java.rmi.Remote;
import java.rmi.server.RemoteCall;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@SuppressWarnings("deprecation") // The JDK uses RemoteCall for both dispatch paths.
class RmiServerDispatchTest {

  @Test
  void onlyMatchingCallAndTargetCanClaimParentOnce() {
    Context parent = Context.root();
    RemoteCall call = mock(RemoteCall.class);
    RemoteCall otherCall = mock(RemoteCall.class);
    Remote target = new Remote() {};
    Remote otherTarget = new Remote() {};
    RmiServerDispatch previous = RmiServerDispatch.enter(parent, call);
    try {
      RmiServerDispatch.setTarget(target, otherCall);
      RmiServerDispatch.inputReleased(call);
      assertThat(RmiServerDispatch.take(target)).isNull();

      RmiServerDispatch.setTarget(target, call);
      RmiServerDispatch.inputReleased(otherCall);
      assertThat(RmiServerDispatch.take(target)).isNull();

      RmiServerDispatch.inputReleased(call);
      RmiServerDispatch.disarm(otherCall);
      assertThat(RmiServerDispatch.take(otherTarget)).isNull();
      assertThat(RmiServerDispatch.take(target))
          .isNotNull()
          .extracting(RmiServerDispatch::parentContext)
          .isSameAs(parent);

      RmiServerDispatch.setTarget(target, call);
      RmiServerDispatch.inputReleased(call);
      assertThat(RmiServerDispatch.take(target)).isNull();
    } finally {
      RmiServerDispatch.exit(previous);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void closingClaimWindowPreventsFinalReleaseFromRearming(boolean exceptionLogging) {
    RemoteCall call = mock(RemoteCall.class);
    Remote target = new Remote() {};
    RmiServerDispatch previous = RmiServerDispatch.enter(Context.root(), call);
    try {
      RmiServerDispatch.setTarget(target, call);
      RmiServerDispatch.inputReleased(call);
      if (exceptionLogging) {
        RmiServerDispatch.disarm();
      } else {
        RmiServerDispatch.disarm(call);
      }
      assertThat(RmiServerDispatch.take(target)).isNull();

      RmiServerDispatch.inputReleased(call);
      assertThat(RmiServerDispatch.take(target)).isNull();
    } finally {
      RmiServerDispatch.exit(previous);
    }
  }

  @Test
  void nestedCallWithoutParentDoesNotConsumeOuterParent() {
    Context parent = Context.root();
    RemoteCall call = mock(RemoteCall.class);
    Remote target = new Remote() {};
    RmiServerDispatch previous = RmiServerDispatch.enter(parent, call);
    try {
      RmiServerDispatch.setTarget(target, call);
      RmiServerDispatch.inputReleased(call);
      RmiServerDispatch outer = RmiServerDispatch.enter(null, mock(RemoteCall.class));
      try {
        assertThat(RmiServerDispatch.take(target)).isNull();
      } finally {
        RmiServerDispatch.exit(outer);
      }
      assertThat(RmiServerDispatch.take(target))
          .isNotNull()
          .extracting(RmiServerDispatch::parentContext)
          .isSameAs(parent);
    } finally {
      RmiServerDispatch.exit(previous);
    }
  }
}
