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
  @Nullable private final InjectionState.HeadMatcher headMatcher;
  @Nullable private LongSupplier effectiveLength;
  private long originalLength = UNKNOWN_LENGTH;
  private long adjustedLength;
  private boolean settingLength;
  private long bodyGeneration;
  private long outputGeneration;
  private long writerGeneration;
  private boolean writer;

  public ResponseBodyState(Predicate<ResponseBodyState> currentRequest, boolean jetty) {
    this.currentRequest = currentRequest;
    headMatcher = jetty ? new InjectionState.HeadMatcher() : null;
  }

  public boolean isJetty() {
    return headMatcher != null;
  }

  @Nullable
  InjectionState.HeadMatcher getHeadMatcher() {
    return headMatcher;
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
      boolean resetOutput, boolean resetWriter, boolean resetLength, LongConsumer setNativeLength) {
    bodyGeneration++;
    if (headMatcher != null) {
      headMatcher.reset();
    }
    if (resetOutput) {
      outputGeneration++;
      writer = false;
    }
    if (resetWriter) {
      writerGeneration++;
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

  public long getBodyGeneration() {
    return bodyGeneration;
  }

  public long getOutputGeneration() {
    return outputGeneration;
  }

  public long getWriterGeneration() {
    return writerGeneration;
  }

  public void useWriter() {
    writer = true;
  }

  public boolean isWriter() {
    return (headMatcher != null || bodyGeneration != 0) && writer;
  }
}
