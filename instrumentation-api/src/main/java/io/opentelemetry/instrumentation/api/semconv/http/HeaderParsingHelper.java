/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.semconv.http;

import io.opentelemetry.instrumentation.api.semconv.network.internal.AddressAndPortExtractor.AddressPortSink;
import javax.annotation.Nullable;

final class HeaderParsingHelper {

  // RFC 7239 sections 4 and 7.1: semicolons separate parameters and commas separate
  // proxy hops. Neither is a separator inside a quoted string.
  @Nullable
  static String getForwardedParameter(String header, String name) {
    int nameStart = 0;
    boolean quoted = false;
    for (int i = 0; i < header.length(); i++) {
      char c = header.charAt(i);
      if (c == '"') {
        quoted = !quoted;
      } else if (quoted) {
        if (c == '\\') {
          i++;
        }
      } else if (c == ';' || c == ',') {
        nameStart = i + 1;
      } else if (i == nameStart && isWhitespace(c)) {
        nameStart++;
      } else if (c == '='
          && i - nameStart == name.length()
          && header.regionMatches(true, nameStart, name, 0, name.length())) {
        return readForwardedValue(header, i + 1);
      }
    }
    return null;
  }

  @Nullable
  private static String readForwardedValue(String header, int start) {
    if (start < header.length() && header.charAt(start) == '"') {
      return readQuotedString(header, start + 1);
    }
    int end = start;
    while (end < header.length()) {
      char c = header.charAt(end);
      if (c == ';' || c == ',' || c == '"' || isWhitespace(c)) {
        break;
      }
      end++;
    }
    return start == end ? null : header.substring(start, end);
  }

  @Nullable
  private static String readQuotedString(String header, int start) {
    StringBuilder unescaped = null;
    for (int i = start; i < header.length(); i++) {
      char c = header.charAt(i);
      if (c == '"') {
        if (unescaped != null) {
          return unescaped.append(header, start, i).toString();
        }
        return start == i ? null : header.substring(start, i);
      }
      if (c == '\\') {
        if (unescaped == null) {
          unescaped = new StringBuilder();
        }
        // Drop the backslash and keep the escaped character at the start of the next segment.
        unescaped.append(header, start, i);
        start = i + 1;
        i++;
      }
    }
    return null; // missing closing quote
  }

  private static boolean isWhitespace(char c) {
    return c == ' ' || c == '\t';
  }

  static boolean notFound(int pos, int end) {
    return pos < 0 || pos >= end;
  }

  static void setPort(AddressPortSink sink, String header, int start, int end) {
    if (start == end) {
      return;
    }
    try {
      sink.setPort(Integer.parseInt(header.substring(start, end)));
    } catch (NumberFormatException ignored) {
      // malformed port, ignoring
    }
  }

  private HeaderParsingHelper() {}
}
