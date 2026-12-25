/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.rmi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.rmi.Remote;
import java.rmi.server.RemoteCall;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@SuppressWarnings("deprecation") // The JDK uses RemoteCall for both dispatch paths.
class RmiServerDispatchTest {

  @Test
  void onlyMatchingCallAndTargetCanClaimPayloadOnce() {
    ContextPayload payload = payloadReturningParent();
    RemoteCall call = mock(RemoteCall.class);
    RemoteCall otherCall = mock(RemoteCall.class);
    Remote target = new Remote() {};
    Remote otherTarget = new Remote() {};
    RmiServerDispatch previous = RmiServerDispatch.enter(payload, call);
    try {
      RmiServerDispatch.setTarget(target, otherCall);
      RmiServerDispatch.inputReleased(call);
      assertThat(RmiServerDispatch.takeParentContext(target)).isNull();

      RmiServerDispatch.setTarget(target, call);
      RmiServerDispatch.inputReleased(otherCall);
      assertThat(RmiServerDispatch.takeParentContext(target)).isNull();

      RmiServerDispatch.inputReleased(call);
      RmiServerDispatch.disarm(otherCall);
      assertThat(RmiServerDispatch.takeParentContext(otherTarget)).isNull();
      assertThat(RmiServerDispatch.takeParentContext(target)).isNotNull();

      RmiServerDispatch.setTarget(target, call);
      RmiServerDispatch.inputReleased(call);
      assertThat(RmiServerDispatch.takeParentContext(target)).isNull();
    } finally {
      RmiServerDispatch.exit(previous);
    }
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void closingClaimWindowPreventsFinalReleaseFromRearming(boolean exceptionLogging) {
    RemoteCall call = mock(RemoteCall.class);
    Remote target = new Remote() {};
    RmiServerDispatch previous = RmiServerDispatch.enter(payloadReturningParent(), call);
    try {
      RmiServerDispatch.setTarget(target, call);
      RmiServerDispatch.inputReleased(call);
      if (exceptionLogging) {
        RmiServerDispatch.disarm();
      } else {
        RmiServerDispatch.disarm(call);
      }
      assertThat(RmiServerDispatch.takeParentContext(target)).isNull();

      RmiServerDispatch.inputReleased(call);
      assertThat(RmiServerDispatch.takeParentContext(target)).isNull();
    } finally {
      RmiServerDispatch.exit(previous);
    }
  }

  @Test
  void nestedCallWithoutPayloadDoesNotConsumeOuterPayload() {
    ContextPayload payload = payloadReturningParent();
    RemoteCall call = mock(RemoteCall.class);
    Remote target = new Remote() {};
    RmiServerDispatch previous = RmiServerDispatch.enter(payload, call);
    try {
      RmiServerDispatch.setTarget(target, call);
      RmiServerDispatch.inputReleased(call);
      RmiServerDispatch outer = RmiServerDispatch.enter(null, mock(RemoteCall.class));
      try {
        assertThat(RmiServerDispatch.takeParentContext(target)).isNull();
      } finally {
        RmiServerDispatch.exit(outer);
      }
      assertThat(RmiServerDispatch.takeParentContext(target)).isNotNull();
    } finally {
      RmiServerDispatch.exit(previous);
    }
  }

  private static ContextPayload payloadReturningParent() {
    ContextPayload payload = mock(ContextPayload.class);
    when(payload.extractParentContext(any(), any())).thenAnswer(returnsFirstArg());
    return payload;
  }
}
