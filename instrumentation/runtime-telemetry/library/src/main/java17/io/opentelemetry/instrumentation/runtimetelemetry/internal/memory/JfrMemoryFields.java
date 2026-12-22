/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.runtimetelemetry.internal.memory;

import javax.annotation.Nullable;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedObject;

final class JfrMemoryFields {

  @Nullable
  static RecordedObject getSpace(RecordedEvent event, String field) {
    if (event.hasField(field) && event.getValue(field) instanceof RecordedObject space) {
      return space;
    }
    return null;
  }

  static long getLongOrPrevious(
      @Nullable RecordedObject source, String field, boolean selected, long previous) {
    return selected && source != null && source.hasField(field) ? source.getLong(field) : previous;
  }

  private JfrMemoryFields() {}
}
