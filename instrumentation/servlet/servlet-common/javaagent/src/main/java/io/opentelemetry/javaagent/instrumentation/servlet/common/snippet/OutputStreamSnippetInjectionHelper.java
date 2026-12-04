/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.common.snippet;

import static java.util.logging.Level.FINE;

import io.opentelemetry.javaagent.bootstrap.servlet.InjectionState;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.util.function.Supplier;
import java.util.logging.Logger;
import javax.annotation.Nullable;

public class OutputStreamSnippetInjectionHelper {

  private static final Logger logger =
      Logger.getLogger(OutputStreamSnippetInjectionHelper.class.getName());

  private final Supplier<String> snippetSupplier;

  public OutputStreamSnippetInjectionHelper(Supplier<String> snippetSupplier) {
    this.snippetSupplier = snippetSupplier;
  }

  public String getSnippet() {
    return snippetSupplier.get();
  }

  // A Boolean skips the original write. An InjectionState keeps the guard until the write exits.
  @Nullable
  public Object enterWrite(InjectionState state, OutputStream out, byte[] bytes, int off, int len)
      throws IOException {
    if (!state.enterStreamWrite()) {
      return null;
    }
    boolean original = false;
    try {
      original = !handleWrite(state, out, bytes, off, len);
      return original ? state : true;
    } finally {
      if (!original) {
        state.exitStreamWrite();
      }
    }
  }

  @Nullable
  public Object enterWrite(InjectionState state, OutputStream out, int b) throws IOException {
    if (!state.enterStreamWrite()) {
      return null;
    }
    boolean original = false;
    try {
      original = !handleWrite(state, out, b);
      return original ? state : true;
    } finally {
      if (!original) {
        state.exitStreamWrite();
      }
    }
  }

  public static void exitWrite(@Nullable Object token) {
    if (token instanceof InjectionState) {
      ((InjectionState) token).exitStreamWrite();
    }
  }

  /**
   * return true means this method performed the injection, return false means it didn't inject
   * anything Servlet3OutputStreamWriteAdvice would skip the write method when the return value is
   * true, and would write the original bytes when the return value is false.
   */
  public boolean handleWrite(
      InjectionState state, OutputStream out, byte[] original, int off, int length)
      throws IOException {
    if (!state.shouldProcessWrite()) {
      return false;
    }
    int endOfHeadTagPosition;
    int endExclusive = off + length;
    boolean endOfHeadTagFound = false;
    for (endOfHeadTagPosition = off; endOfHeadTagPosition < endExclusive; endOfHeadTagPosition++) {
      if (state.processByte(original[endOfHeadTagPosition])) {
        endOfHeadTagFound = true;
        break;
      }
    }
    if (!endOfHeadTagFound) {
      return false;
    }

    if (state.getWrapper().isNotSafeToInject()) {
      return false;
    }
    byte[] snippetBytes;
    try {
      snippetBytes = snippetSupplier.get().getBytes(state.getCharacterEncoding());
    } catch (UnsupportedEncodingException e) {
      logger.log(FINE, "Failed getting snippet bytes", e);
      return false;
    }
    // updating Content-Length before any further writing in case that writing triggers a flush
    if (!state.getWrapper().updateContentLengthIfPreviouslySet()) {
      return false;
    }
    out.write(original, off, endOfHeadTagPosition - off + 1);
    out.write(snippetBytes);
    out.write(original, endOfHeadTagPosition + 1, endExclusive - endOfHeadTagPosition - 1);
    return true;
  }

  public boolean handleWrite(InjectionState state, OutputStream out, int b) throws IOException {
    if (!state.shouldProcessWrite()) {
      return false;
    }
    if (!state.processByte(b)) {
      return false;
    }

    if (state.getWrapper().isNotSafeToInject()) {
      return false;
    }
    byte[] snippetBytes;
    try {
      snippetBytes = snippetSupplier.get().getBytes(state.getCharacterEncoding());
    } catch (UnsupportedEncodingException e) {
      logger.log(FINE, "Failed getting snippet bytes", e);
      return false;
    }
    if (!state.getWrapper().updateContentLengthIfPreviouslySet()) {
      return false;
    }
    out.write(b);

    out.write(snippetBytes);
    return true;
  }
}
