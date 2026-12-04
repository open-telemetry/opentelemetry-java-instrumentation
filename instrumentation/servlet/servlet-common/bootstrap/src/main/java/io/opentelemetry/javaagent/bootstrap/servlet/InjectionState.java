/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.bootstrap.servlet;

import java.io.OutputStream;
import javax.annotation.Nullable;

public final class InjectionState {
  private static final int HEAD_TAG_WRITTEN_FAKE_VALUE = -1;
  private static final int HEAD_TAG_PREFIX_LENGTH = "<head".length();
  private final SnippetInjectingResponseWrapper wrapper;
  @Nullable private final ResponseBodyState body;
  private final boolean writer;
  private long bodyGeneration;
  private final long outputGeneration;
  private int headTagBytesSeen = 0;

  public InjectionState(SnippetInjectingResponseWrapper wrapper) {
    this(wrapper, null, false);
  }

  public InjectionState(
      SnippetInjectingResponseWrapper wrapper, @Nullable ResponseBodyState body, boolean writer) {
    this.wrapper = wrapper;
    this.body = body;
    this.writer = writer;
    bodyGeneration = body == null ? 0 : body.getBodyGeneration();
    outputGeneration = currentOutputGeneration();
  }

  // only used by tests
  public int getHeadTagBytesSeen() {
    return headTagBytesSeen;
  }

  public String getCharacterEncoding() {
    return wrapper.getCharacterEncoding();
  }

  public boolean isHeadTagWritten() {
    return headTagBytesSeen == HEAD_TAG_WRITTEN_FAKE_VALUE
        && (body == null || bodyGeneration == body.getBodyGeneration());
  }

  public boolean shouldProcessWrite() {
    if (body != null) {
      if (writer) {
        if (!isCurrentOutput() || !body.isCurrentRequest()) {
          return false;
        }
        body.useWriter();
      } else if (!isCurrentOutput() || body.isWriter()) {
        return false;
      }
      if (bodyGeneration != body.getBodyGeneration()) {
        bodyGeneration = body.getBodyGeneration();
        headTagBytesSeen = 0;
      }
    }
    if (isHeadTagWritten()) {
      return false;
    }
    if (!wrapper.isContentTypeTextHtml()) {
      // A partial head tag must not span writes of non-HTML content.
      headTagBytesSeen = 0;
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
    return body == null ? 0 : writer ? body.getWriterGeneration() : body.getOutputGeneration();
  }

  /**
   * Returns true when the byte is the last character of "<head>" and now is the right time to
   * inject. Otherwise, returns false.
   */
  public boolean processByte(int b) {
    if (isHeadTagWritten()) {
      return false;
    }
    if (inHeadTag(b)) {
      headTagBytesSeen++;
    } else {
      headTagBytesSeen = b == '<' ? 1 : 0;
    }
    if (headTagBytesSeen > HEAD_TAG_PREFIX_LENGTH && b == '>') {
      setHeadTagWritten();
      return true;
    } else {
      return false;
    }
  }

  private void setHeadTagWritten() {
    headTagBytesSeen = HEAD_TAG_WRITTEN_FAKE_VALUE;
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

  public SnippetInjectingResponseWrapper getWrapper() {
    return wrapper;
  }
}
