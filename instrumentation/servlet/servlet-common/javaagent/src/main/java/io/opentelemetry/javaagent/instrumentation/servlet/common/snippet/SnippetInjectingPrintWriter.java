/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.common.snippet;

import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState;
import io.opentelemetry.javaagent.bootstrap.servlet.ResponseBodyState;
import io.opentelemetry.javaagent.bootstrap.servlet.SnippetInjectingResponseWrapper;
import java.io.PrintWriter;
import javax.annotation.Nullable;

public class SnippetInjectingPrintWriter extends PrintWriter {
  private final String snippet;
  private final InjectionState state;

  public SnippetInjectingPrintWriter(
      PrintWriter writer, String snippet, SnippetInjectingResponseWrapper wrapper) {
    this(writer, snippet, wrapper, null);
  }

  public SnippetInjectingPrintWriter(
      PrintWriter writer,
      String snippet,
      SnippetInjectingResponseWrapper wrapper,
      @Nullable ResponseBodyState body) {
    super(writer);
    state = new InjectionState(wrapper, body, true);
    this.snippet = snippet;
  }

  public boolean isCurrentOutput() {
    return state.isCurrentOutput();
  }

  @Override
  public void write(String s, int off, int len) {
    if (!state.shouldProcessWrite()) {
      super.write(s, off, len);
      return;
    }
    for (int i = off; i < s.length() && i - off < len; i++) {
      super.write(s.charAt(i));
      processCharacter(s.charAt(i));
    }
  }

  @Override
  public void write(int b) {
    boolean process = state.shouldProcessWrite();
    super.write(b);
    if (process) {
      processCharacter(b);
    }
  }

  @Override
  public void write(char[] buf, int off, int len) {
    if (!state.shouldProcessWrite()) {
      super.write(buf, off, len);
      return;
    }
    for (int i = off; i < buf.length && i - off < len; i++) {
      super.write(buf[i]);
      processCharacter(buf[i]);
    }
  }

  private void processCharacter(int b) {
    boolean endOfHeadTagFound = state.processByte(b);
    if (!endOfHeadTagFound) {
      return;
    }

    if (!state.getWrapper().isNotSafeToInject()
        && state.getWrapper().updateContentLengthIfPreviouslySet()) {
      super.write(snippet);
    }
  }
}
