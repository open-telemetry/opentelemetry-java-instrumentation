/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import javax.annotation.Nullable;

public final class ResponseBodyState {
  public static final long UNKNOWN_LENGTH = Long.MIN_VALUE;
  private final Predicate<ResponseBodyState> currentRequest;
  private final InjectionState.HeadTagMatcher headTagMatcher = new InjectionState.HeadTagMatcher();
  @Nullable private LongSupplier effectiveLength;
  private long originalLength = UNKNOWN_LENGTH;
  private long adjustedLength;
  private boolean wrapperLengthDeclared;
  private boolean settingLength;
  private long bodyGeneration;
  private long outputGeneration;
  private long writerGeneration;
  private boolean writer;

  public ResponseBodyState(Predicate<ResponseBodyState> currentRequest) {
    this.currentRequest = currentRequest;
  }

  public boolean isCurrentRequest() {
    return currentRequest.test(this);
  }

  public void setEffectiveLengthReader(LongSupplier effectiveLength) {
    this.effectiveLength = effectiveLength;
  }

  public long getEffectiveLength() {
    return effectiveLength == null ? UNKNOWN_LENGTH : effectiveLength.getAsLong();
  }

  public void applicationSetLength(long declaredLength) {
    if (hasOwnedLength() && getEffectiveLength() == declaredLength) {
      originalLength = UNKNOWN_LENGTH;
    }
  }

  public boolean hasOwnedLength() {
    return !settingLength && originalLength != UNKNOWN_LENGTH;
  }

  public boolean adjustLength(long length, long replacement, Runnable setter) {
    settingLength = true;
    try {
      setter.run();
      if (getEffectiveLength() != replacement) {
        return false;
      }
      originalLength = length;
      adjustedLength = replacement;
      return true;
    } finally {
      settingLength = false;
    }
  }

  public void discard(
      boolean resetOutput,
      boolean resetWriter,
      boolean resetMode,
      boolean resetLength,
      LongConsumer setNativeLength) {
    synchronized (this) {
      bodyGeneration++;
      headTagMatcher.reset();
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
    // Discarding body bytes does not usually discard response headers.
    if (!resetLength && hasOwnedLength() && getEffectiveLength() == adjustedLength) {
      setNativeLength.accept(originalLength);
      if (getEffectiveLength() == adjustedLength) {
        return;
      }
    }
    originalLength = UNKNOWN_LENGTH;
  }

  public long getReplacementLength() {
    long length = getEffectiveLength();
    return hasOwnedLength() && length == adjustedLength ? UNKNOWN_LENGTH : length;
  }

  public void recordWrapperLength() {
    wrapperLengthDeclared = true;
  }

  public long getInjectionLength(long localLength) {
    if (getBodyGeneration() != 0 || (localLength == -1 && wrapperLengthDeclared)) {
      return getReplacementLength();
    }
    if (localLength != -1) {
      long effectiveLength = getReplacementLength();
      if (effectiveLength != UNKNOWN_LENGTH) {
        return effectiveLength;
      }
    }
    return localLength;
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
  }

  public synchronized boolean isWriter() {
    return bodyGeneration != 0 && writer;
  }

  InjectionState.HeadTagMatcher getHeadTagMatcher() {
    return headTagMatcher;
  }
}
