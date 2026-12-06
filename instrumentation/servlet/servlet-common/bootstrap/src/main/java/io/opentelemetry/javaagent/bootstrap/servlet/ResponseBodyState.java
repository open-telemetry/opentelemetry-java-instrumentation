/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import java.util.function.Predicate;

public final class ResponseBodyState {
  private final Predicate<ResponseBodyState> currentRequest;
  private final InjectionState.HeadTagMatcher headTagMatcher = new InjectionState.HeadTagMatcher();
  private long bodyGeneration;
  private long outputGeneration;
  private long writerGeneration;
  private long writerBodyGeneration;
  private boolean writer;
  private boolean injectionSuspended;
  private boolean lengthUncertain;

  public ResponseBodyState(Predicate<ResponseBodyState> currentRequest) {
    this.currentRequest = currentRequest;
  }

  public boolean isCurrentRequest() {
    return currentRequest.test(this);
  }

  public synchronized void discardBody(
      boolean resetOutput, boolean resetWriter, boolean resetMode) {
    bodyGeneration++;
    headTagMatcher.reset();
    injectionSuspended = false;
    if (resetOutput) {
      outputGeneration++;
    }
    if (resetWriter) {
      writerGeneration++;
    }
    if (resetOutput || resetWriter || resetMode) {
      writer = false;
    }
  }

  public synchronized void clearOutputMode() {
    writer = false;
  }

  public synchronized void suspendInjection() {
    injectionSuspended = true;
  }

  public synchronized void markLengthUncertain() {
    lengthUncertain = true;
  }

  public synchronized boolean isInjectionSuspended() {
    return injectionSuspended || lengthUncertain;
  }

  public synchronized long getBodyGeneration() {
    return bodyGeneration;
  }

  public synchronized long getOutputGeneration() {
    return outputGeneration;
  }

  public synchronized long getWriterGeneration() {
    return writerGeneration;
  }

  public synchronized void useWriter() {
    writer = true;
    writerBodyGeneration = bodyGeneration;
  }

  public synchronized void useStream() {
    // resetBuffer() need not clear writer mode. A successful stream acquisition after
    // a discard is evidence that the old writer selection no longer applies.
    if (writerBodyGeneration != bodyGeneration) {
      writer = false;
    }
  }

  public synchronized boolean isWriter() {
    return bodyGeneration != 0 && writer;
  }

  InjectionState.HeadTagMatcher getHeadTagMatcher() {
    return headTagMatcher;
  }
}
