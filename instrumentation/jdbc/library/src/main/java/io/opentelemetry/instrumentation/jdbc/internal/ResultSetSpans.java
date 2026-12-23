/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** The spans of a connection that wait for their result set to be closed. */
final class ResultSetSpans {

  // a WeakHashMap removes the entries of collected spans on each access, also on virtual threads
  private final Map<ResultSetSpan, Boolean> spans = new WeakHashMap<>();
  private boolean connectionClosed;

  /** Returns {@code false} when the connection is closed. */
  boolean add(ResultSetSpan span) {
    synchronized (spans) {
      if (connectionClosed) {
        return false;
      }
      spans.put(span, true);
      return true;
    }
  }

  void remove(ResultSetSpan span) {
    synchronized (spans) {
      spans.remove(span);
    }
  }

  void setConnectionClosed() {
    synchronized (spans) {
      connectionClosed = true;
    }
  }

  // a copy, so that the spans are ended outside the lock
  List<ResultSetSpan> toList() {
    synchronized (spans) {
      return new ArrayList<>(spans.keySet());
    }
  }

  // visible for testing
  int size() {
    synchronized (spans) {
      return spans.size();
    }
  }
}
