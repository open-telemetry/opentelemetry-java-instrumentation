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
  private long bodyGeneration;
  private final long outputGeneration;
  private final HeadMatcher headMatcher;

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
    HeadMatcher sharedMatcher = body == null ? null : body.getHeadMatcher();
    headMatcher = sharedMatcher == null ? new HeadMatcher() : sharedMatcher;
  }

  // only used by tests
  public int getHeadTagBytesSeen() {
    return headMatcher.bytesSeen;
  }

  public String getCharacterEncoding() {
    return wrapper.getCharacterEncoding();
  }

  public boolean isHeadTagWritten() {
    return headMatcher.isMatched()
        && (body == null || body.isJetty() || bodyGeneration == body.getBodyGeneration());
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
      if (!body.isJetty() && bodyGeneration != body.getBodyGeneration()) {
        bodyGeneration = body.getBodyGeneration();
        headMatcher.reset();
      }
    }
    if (isHeadTagWritten()) {
      return false;
    }
    if (!wrapper.isContentTypeTextHtml()) {
      // A partial head tag must not span writes of non-HTML content.
      headMatcher.reset();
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

  public boolean enterStreamWrite() {
    if (body == null || !body.isJetty()) {
      return true;
    }
    if (headMatcher.writing) {
      return false;
    }
    // Jetty's include stream may delegate to another stream bound to the same body.
    headMatcher.writing = true;
    return true;
  }

  public void exitStreamWrite() {
    headMatcher.writing = false;
  }

  private long currentOutputGeneration() {
    return body == null ? 0 : writer ? body.getWriterGeneration() : body.getOutputGeneration();
  }

  /**
   * Returns true when the byte is the last character of "<head>" and now is the right time to
   * inject. Otherwise, returns false.
   */
  public boolean processByte(int b) {
    return headMatcher.processByte(b);
  }

  public SnippetInjectingResponseWrapper getWrapper() {
    return wrapper;
  }

  static final class HeadMatcher {
    private static final int MATCHED = -1;
    private static final String HEAD_TAG_PREFIX = "<head";

    private int bytesSeen;
    private boolean writing;

    boolean isMatched() {
      return bytesSeen == MATCHED;
    }

    void reset() {
      bytesSeen = 0;
    }

    boolean processByte(int b) {
      if (isMatched()) {
        return false;
      }
      if (inHeadTag(b)) {
        bytesSeen++;
      } else {
        bytesSeen = b == '<' ? 1 : 0;
      }
      if (bytesSeen > HEAD_TAG_PREFIX.length() && b == '>') {
        bytesSeen = MATCHED;
        return true;
      }
      return false;
    }

    private boolean inHeadTag(int b) {
      if (bytesSeen < HEAD_TAG_PREFIX.length()) {
        return HEAD_TAG_PREFIX.charAt(bytesSeen) == b;
      }
      return bytesSeen > HEAD_TAG_PREFIX.length() || b == '>' || Character.isWhitespace(b);
    }
  }
}
