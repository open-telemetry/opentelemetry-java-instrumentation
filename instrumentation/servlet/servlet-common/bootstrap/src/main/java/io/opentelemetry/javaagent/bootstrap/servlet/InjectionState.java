/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import java.io.OutputStream;
import java.lang.ref.WeakReference;
import javax.annotation.Nullable;

// Shared by response wrappers for one response body, including async redispatch.
public final class InjectionState {
  private static final int HEAD_TAG_WRITTEN_FAKE_VALUE = -1;
  private static final int HEAD_TAG_PREFIX_LENGTH = "<head".length();
  private SnippetInjectingResponseWrapper wrapper;
  private SnippetInjectingResponseWrapper contentLengthWrapper;
  @Nullable private WeakReference<Object> contentLengthResponse;
  private int headTagBytesSeen = 0;
  private boolean headTagWritten;
  private long contentLength = -1;
  private boolean contentLengthAdjusted;
  private boolean writer;
  private boolean forwardPending;
  private long resetSequence;

  public InjectionState(SnippetInjectingResponseWrapper wrapper) {
    this.wrapper = wrapper;
    contentLengthWrapper = wrapper;
  }

  public void setWrapper(SnippetInjectingResponseWrapper wrapper) {
    this.wrapper = wrapper;
  }

  public void setContentLengthWrapper(SnippetInjectingResponseWrapper wrapper) {
    contentLengthWrapper = wrapper;
  }

  public void setContentLengthResponse(Object response) {
    contentLengthResponse = new WeakReference<>(response);
  }

  @Nullable
  public Object getContentLengthResponse() {
    return contentLengthResponse == null ? null : contentLengthResponse.get();
  }

  public void useWriter() {
    writer = true;
  }

  public void beginForward() {
    forwardPending = true;
  }

  public void setContentLength(long contentLength) {
    this.contentLength = contentLength;
    contentLengthAdjusted = false;
  }

  public void markContentLengthAdjusted() {
    contentLengthAdjusted = true;
  }

  public boolean isContentLengthAdjusted() {
    return contentLengthAdjusted;
  }

  public long getContentLength() {
    return contentLength;
  }

  public boolean hasContentLength() {
    return contentLength != -1;
  }

  public void resetBuffer() {
    contentLengthWrapper.resetContentLengthIfPreviouslyAdjusted();
    headTagBytesSeen = 0;
    headTagWritten = false;
    if (forwardPending) {
      forwardPending = false;
      writer = false;
    }
    resetSequence++;
  }

  public void reset() {
    headTagBytesSeen = 0;
    headTagWritten = false;
    contentLength = -1;
    contentLengthAdjusted = false;
    writer = false;
    forwardPending = false;
    resetSequence++;
  }

  public long getResetSequence() {
    return resetSequence;
  }

  public void resetForForward() {
    if (forwardPending) {
      resetBuffer();
    }
  }

  public void finishForward(boolean successful) {
    if (!forwardPending) {
      return;
    }
    if (successful) {
      resetBuffer();
    } else {
      forwardPending = false;
    }
  }

  public String getCharacterEncoding() {
    return wrapper.getCharacterEncoding();
  }

  public boolean isHeadTagWritten() {
    return headTagWritten;
  }

  // only used by tests
  public int getHeadTagBytesSeen() {
    return headTagBytesSeen;
  }

  public boolean shouldProcessWrite() {
    if (isHeadTagWritten() || !isCurrentRequest()) {
      return false;
    }
    if (!wrapper.isContentTypeTextHtml()) {
      // A partial head tag must not span writes of non-HTML content.
      headTagBytesSeen = 0;
      return false;
    }
    return true;
  }

  public boolean isCurrentRequest() {
    return wrapper.isCurrentRequest();
  }

  /**
   * Returns true when the byte is the last character of "<head>" and now is the right time to
   * inject. Otherwise, returns false.
   */
  public boolean processByte(int b) {
    if (isHeadTagWritten()) {
      return false;
    }
    headTagBytesSeen = matchHeadTagByte(headTagBytesSeen, b);
    return finishHeadTag(headTagBytesSeen);
  }

  private boolean finishHeadTag(int bytesSeen) {
    if (bytesSeen == HEAD_TAG_WRITTEN_FAKE_VALUE) {
      headTagWritten = true;
      return true;
    }
    return false;
  }

  private static int matchHeadTagByte(int bytesSeen, int b) {
    if (!inHeadTag(bytesSeen, b)) {
      return b == '<' ? 1 : 0;
    }
    return bytesSeen >= HEAD_TAG_PREFIX_LENGTH && b == '>'
        ? HEAD_TAG_WRITTEN_FAKE_VALUE
        : bytesSeen + 1;
  }

  private static boolean inHeadTag(int headTagBytesSeen, int b) {
    if (headTagBytesSeen == 0 && b == '<') {
      return true;
    } else if (headTagBytesSeen == 1 && b == 'h') {
      return true;
    } else if (headTagBytesSeen == 2 && b == 'e') {
      return true;
    } else if (headTagBytesSeen == 3 && b == 'a') {
      return true;
    } else if (headTagBytesSeen == 4 && b == 'd') {
      return true;
    } else if (headTagBytesSeen == 5 && (b == '>' || Character.isWhitespace(b))) {
      return true;
    } else {
      return headTagBytesSeen > 5;
    }
  }

  public SnippetInjectingResponseWrapper getWrapper() {
    return wrapper;
  }

  public SnippetInjectingResponseWrapper getContentLengthWrapper() {
    return contentLengthWrapper;
  }

  public static final class StreamState {
    private final InjectionState bodyState;
    private long resetSequence;
    private int headTagBytesSeen;

    public StreamState(InjectionState bodyState) {
      this.bodyState = bodyState;
      resetSequence = bodyState.resetSequence;
    }

    public InjectionState getBodyState() {
      return bodyState;
    }

    public boolean isCurrentBinding(OutputStream stream) {
      return bodyState.wrapper.isCurrentBinding(stream, this);
    }

    public boolean isHeadTagWritten() {
      return bodyState.isHeadTagWritten();
    }

    public boolean shouldProcessWrite() {
      if (bodyState.writer || isHeadTagWritten()) {
        return false;
      }
      // Discard the partial match after a reset without walking the request's stream registry.
      if (resetSequence != bodyState.resetSequence) {
        resetSequence = bodyState.resetSequence;
        headTagBytesSeen = 0;
      }
      if (!bodyState.wrapper.isContentTypeTextHtml()) {
        headTagBytesSeen = 0;
        return false;
      }
      return true;
    }

    public boolean processByte(int b) {
      if (isHeadTagWritten()) {
        return false;
      }
      headTagBytesSeen = matchHeadTagByte(headTagBytesSeen, b);
      return bodyState.finishHeadTag(headTagBytesSeen);
    }

    // only used by tests
    public int getHeadTagBytesSeen() {
      return headTagBytesSeen;
    }
  }
}
