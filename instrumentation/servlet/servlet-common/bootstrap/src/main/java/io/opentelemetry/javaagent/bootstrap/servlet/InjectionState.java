/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import java.io.OutputStream;
import javax.annotation.Nullable;

public final class InjectionState {
  private final SnippetInjectingResponseWrapper wrapper;
  @Nullable private final ResponseBodyState body;
  private final boolean writer;
  private final long outputGeneration;
  private final HeadTagMatcher headTagMatcher;

  public InjectionState(SnippetInjectingResponseWrapper wrapper) {
    this(wrapper, null, false);
  }

  public InjectionState(
      SnippetInjectingResponseWrapper wrapper, @Nullable ResponseBodyState body, boolean writer) {
    this.wrapper = wrapper;
    this.body = body;
    this.writer = writer;
    outputGeneration = currentOutputGeneration();
    headTagMatcher = body == null ? new HeadTagMatcher() : body.getHeadTagMatcher();
  }

  // only used by tests
  public int getHeadTagBytesSeen() {
    return headTagMatcher.getHeadTagBytesSeen();
  }

  public String getCharacterEncoding() {
    return wrapper.getCharacterEncoding();
  }

  public boolean isHeadTagWritten() {
    return headTagMatcher.isHeadTagWritten();
  }

  public boolean shouldProcessWrite() {
    if (isHeadTagWritten()) {
      return false;
    }
    if (body != null) {
      if (body.isInjectionSuspended()) {
        return false;
      }
      if (writer) {
        if (!isCurrentOutput() || !body.isCurrentRequest()) {
          return false;
        }
        body.useWriter();
      } else if (!isCurrentOutput() || !body.isCurrentRequest() || body.isWriter()) {
        // The Servlet API doesn't support writing the same body through both handles.
        // The container may still use the underlying stream in writer mode, but only
        // the writer handles snippet injection.
        return false;
      }
    }
    if (!wrapper.isContentTypeTextHtml()) {
      // A partial head tag must not span writes of non-HTML content.
      headTagMatcher.reset();
      return false;
    }
    return true;
  }

  public boolean isCurrentBinding(OutputStream stream) {
    return isCurrentOutput() && wrapper.isCurrentBinding(stream, this);
  }

  public boolean isCurrentOutput() {
    return outputGeneration == currentOutputGeneration();
  }

  private long currentOutputGeneration() {
    if (body == null) {
      return 0;
    }
    return writer ? body.getWriterGeneration() : body.getOutputGeneration();
  }

  /**
   * Returns true when the byte is the last character of "<head>" and now is the right time to
   * inject. Otherwise, returns false.
   */
  public boolean processByte(int b) {
    return headTagMatcher.processByte(b);
  }

  public SnippetInjectingResponseWrapper getWrapper() {
    return wrapper;
  }

  static final class HeadTagMatcher {
    private static final int HEAD_TAG_WRITTEN_FAKE_VALUE = -1;
    private static final int HEAD_TAG_PREFIX_LENGTH = "<head".length();
    private int headTagBytesSeen;

    synchronized int getHeadTagBytesSeen() {
      return headTagBytesSeen;
    }

    synchronized boolean isHeadTagWritten() {
      return headTagBytesSeen == HEAD_TAG_WRITTEN_FAKE_VALUE;
    }

    synchronized void reset() {
      headTagBytesSeen = 0;
    }

    synchronized boolean processByte(int b) {
      if (isHeadTagWritten()) {
        return false;
      }
      if (inHeadTag(b)) {
        headTagBytesSeen++;
      } else {
        headTagBytesSeen = b == '<' ? 1 : 0;
      }
      if (headTagBytesSeen > HEAD_TAG_PREFIX_LENGTH && b == '>') {
        headTagBytesSeen = HEAD_TAG_WRITTEN_FAKE_VALUE;
        return true;
      }
      return false;
    }

    private boolean inHeadTag(int b) {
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
  }
}
