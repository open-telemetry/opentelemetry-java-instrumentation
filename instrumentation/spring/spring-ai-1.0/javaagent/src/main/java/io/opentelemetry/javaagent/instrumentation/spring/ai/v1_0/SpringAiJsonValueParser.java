/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import io.opentelemetry.api.common.Value;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

final class SpringAiJsonValueParser {

  @Nullable
  static Value<?> parseObject(@Nullable String json) {
    if (json == null || json.isEmpty()) {
      return null;
    }
    Parser parser = new Parser(json);
    parser.skipWhitespace();
    if (!parser.hasMore() || parser.peek() != '{') {
      return null;
    }
    Value<?> value = parser.parseValue();
    if (value == null) {
      return null;
    }
    parser.skipWhitespace();
    return parser.hasMore() ? null : value;
  }

  @Nullable
  static Value<?> parseValueOrString(@Nullable String text) {
    if (text == null) {
      return null;
    }
    Parser parser = new Parser(text);
    parser.skipWhitespace();
    if (parser.hasMore()) {
      Value<?> parsed = parser.parseValue();
      if (parsed != null) {
        parser.skipWhitespace();
        if (!parser.hasMore()) {
          return parsed;
        }
      }
    }
    return Value.of(text);
  }

  private SpringAiJsonValueParser() {}

  private static final class Parser {
    private static final int MAX_DEPTH = 32;

    private final String input;
    private int pos;
    private int depth;

    Parser(String input) {
      this.input = input;
    }

    boolean hasMore() {
      return pos < input.length();
    }

    char peek() {
      return input.charAt(pos);
    }

    void skipWhitespace() {
      while (pos < input.length()) {
        char c = input.charAt(pos);
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
          pos++;
        } else {
          break;
        }
      }
    }

    @Nullable
    Value<?> parseValue() {
      skipWhitespace();
      if (!hasMore()) {
        return null;
      }
      char c = peek();
      return switch (c) {
        case '{' -> parseObject();
        case '[' -> parseArray();
        case '"' -> {
          String str = parseString();
          yield str == null ? null : Value.of(str);
        }
        case 't' -> parseLiteral("true", Value.of(true));
        case 'f' -> parseLiteral("false", Value.of(false));
        case 'n' -> parseLiteral("null", Value.empty());
        default -> (c == '-' || (c >= '0' && c <= '9')) ? parseNumber() : null;
      };
    }

    @Nullable
    private Value<?> parseObject() {
      if (depth >= MAX_DEPTH) {
        return null;
      }
      depth++;
      pos++; // '{'
      skipWhitespace();
      Map<String, Value<?>> map = new LinkedHashMap<>();
      if (hasMore() && peek() == '}') {
        pos++;
        depth--;
        return Value.of(map);
      }
      while (hasMore()) {
        skipWhitespace();
        if (!hasMore() || peek() != '"') {
          return null;
        }
        String key = parseString();
        if (key == null) {
          return null;
        }
        skipWhitespace();
        if (!hasMore() || peek() != ':') {
          return null;
        }
        pos++; // ':'
        Value<?> value = parseValue();
        if (value == null) {
          return null;
        }
        map.put(key, value);
        skipWhitespace();
        if (!hasMore()) {
          return null;
        }
        char next = peek();
        if (next == '}') {
          pos++;
          depth--;
          return Value.of(map);
        }
        if (next != ',') {
          return null;
        }
        pos++; // ','
      }
      return null;
    }

    @Nullable
    private Value<?> parseArray() {
      if (depth >= MAX_DEPTH) {
        return null;
      }
      depth++;
      pos++; // '['
      skipWhitespace();
      List<Value<?>> list = new ArrayList<>();
      if (hasMore() && peek() == ']') {
        pos++;
        depth--;
        return Value.of(list);
      }
      while (hasMore()) {
        Value<?> value = parseValue();
        if (value == null) {
          return null;
        }
        list.add(value);
        skipWhitespace();
        if (!hasMore()) {
          return null;
        }
        char next = peek();
        if (next == ']') {
          pos++;
          depth--;
          return Value.of(list);
        }
        if (next != ',') {
          return null;
        }
        pos++; // ','
      }
      return null;
    }

    @Nullable
    private String parseString() {
      pos++; // '"'
      StringBuilder sb = new StringBuilder();
      while (pos < input.length()) {
        char c = input.charAt(pos++);
        if (c == '"') {
          return sb.toString();
        }
        if (c == '\\') {
          if (pos >= input.length()) {
            return null;
          }
          char esc = input.charAt(pos++);
          switch (esc) {
            case '"', '\\', '/' -> sb.append(esc);
            case 'b' -> sb.append('\b');
            case 'f' -> sb.append('\f');
            case 'n' -> sb.append('\n');
            case 'r' -> sb.append('\r');
            case 't' -> sb.append('\t');
            case 'u' -> {
              if (pos + 4 > input.length()) {
                return null;
              }
              try {
                sb.append((char) Integer.parseInt(input.substring(pos, pos + 4), 16));
                pos += 4;
              } catch (NumberFormatException e) {
                return null;
              }
            }
            default -> {
              return null;
            }
          }
        } else if (c < 0x20) {
          return null;
        } else {
          sb.append(c);
        }
      }
      return null;
    }

    @Nullable
    private Value<?> parseLiteral(String literal, Value<?> value) {
      if (input.startsWith(literal, pos)) {
        pos += literal.length();
        return value;
      }
      return null;
    }

    @Nullable
    private Value<?> parseNumber() {
      int start = pos;
      boolean isFloating = false;
      if (peek() == '-') {
        pos++;
      }
      if (!hasMore()) {
        return null;
      }
      if (peek() == '0') {
        pos++;
      } else if (peek() >= '1' && peek() <= '9') {
        while (hasMore() && peek() >= '0' && peek() <= '9') {
          pos++;
        }
      } else {
        return null;
      }
      if (hasMore() && peek() == '.') {
        isFloating = true;
        pos++;
        if (!hasMore() || peek() < '0' || peek() > '9') {
          return null;
        }
        while (hasMore() && peek() >= '0' && peek() <= '9') {
          pos++;
        }
      }
      if (hasMore() && (peek() == 'e' || peek() == 'E')) {
        isFloating = true;
        pos++;
        if (hasMore() && (peek() == '+' || peek() == '-')) {
          pos++;
        }
        if (!hasMore() || peek() < '0' || peek() > '9') {
          return null;
        }
        while (hasMore() && peek() >= '0' && peek() <= '9') {
          pos++;
        }
      }
      String text = input.substring(start, pos);
      try {
        if (!isFloating) {
          return Value.of(Long.parseLong(text));
        }
        return Value.of(Double.parseDouble(text));
      } catch (NumberFormatException e) {
        try {
          return Value.of(Double.parseDouble(text));
        } catch (NumberFormatException f) {
          return null;
        }
      }
    }
  }
}
