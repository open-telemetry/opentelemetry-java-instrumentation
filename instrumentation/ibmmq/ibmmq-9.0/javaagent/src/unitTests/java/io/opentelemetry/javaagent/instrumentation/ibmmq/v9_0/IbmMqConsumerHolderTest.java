/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.ibmmq.v9_0;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.instrumentation.ibmmq.common.IbmMqConsumerHolder;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class IbmMqConsumerHolderTest {

  @Test
  void replaceDoesNotOverwriteAnAssociationChangedByAnotherRegistration() {
    Object listener = new Object();
    Map<Object, IbmMqConsumerHolder> slots = new HashMap<>();
    VirtualField<Object, IbmMqConsumerHolder> field =
        new VirtualField<Object, IbmMqConsumerHolder>() {
          @Override
          public IbmMqConsumerHolder get(Object object) {
            return slots.get(object);
          }

          @Override
          public void set(Object object, IbmMqConsumerHolder fieldValue) {
            slots.put(object, fieldValue);
          }
        };

    IbmMqConsumerHolder first = new IbmMqConsumerHolder(new Object());
    assertThat(IbmMqConsumerHolder.replace(field, listener, null, first)).isTrue();

    // Another registration finds the listener bound to a different queue manager.
    IbmMqConsumerHolder ambiguous = IbmMqConsumerHolder.ambiguous();
    assertThat(IbmMqConsumerHolder.replace(field, listener, first, ambiguous)).isTrue();

    // A registration that decided on the earlier association must not overwrite that result.
    IbmMqConsumerHolder stale = new IbmMqConsumerHolder(new Object());
    assertThat(IbmMqConsumerHolder.replace(field, listener, first, stale)).isFalse();
    assertThat(field.get(listener)).isSameAs(ambiguous);
  }
}
