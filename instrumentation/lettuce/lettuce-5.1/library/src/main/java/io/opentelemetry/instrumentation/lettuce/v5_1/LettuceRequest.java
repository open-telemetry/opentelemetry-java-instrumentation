/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.lettuce.v5_1;

import static io.opentelemetry.instrumentation.lettuce.common.LettuceArgSplitter.splitArgs;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.RedisCommandSanitizer;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.RedisServerTarget;
import java.net.InetSocketAddress;
import java.util.List;
import javax.annotation.Nullable;

final class LettuceRequest {

  private final RedisCommandSanitizer sanitizer;
  @Nullable private final RedisServerTarget serverTarget;
  @Nullable private String command;
  @Nullable private List<String> argsList;
  @Nullable private String argsString;
  @Nullable private InetSocketAddress peerAddress;
  @Nullable private Long databaseIndex;

  LettuceRequest(RedisCommandSanitizer sanitizer, @Nullable RedisServerTarget serverTarget) {
    this.sanitizer = sanitizer;
    this.serverTarget = serverTarget;
  }

  void setCommand(String command) {
    this.command = command;
  }

  @Nullable
  String getCommand() {
    return command;
  }

  void setArgsList(List<String> argsList) {
    this.argsList = argsList;
  }

  void setArgsString(String argsString) {
    this.argsString = argsString;
  }

  @Nullable
  RedisServerTarget getServerTarget() {
    return serverTarget;
  }

  void setPeerAddress(InetSocketAddress peerAddress) {
    this.peerAddress = peerAddress;
  }

  @Nullable
  InetSocketAddress getPeerAddress() {
    return peerAddress;
  }

  void setDatabaseIndex(long databaseIndex) {
    this.databaseIndex = databaseIndex;
  }

  @Nullable
  Long getDatabaseIndex() {
    return databaseIndex;
  }

  @Nullable
  String getStatement() {
    String cmd = command;
    if (cmd == null) {
      return null;
    }
    List<String> args = argsList;
    if (args == null) {
      args = splitArgs(argsString);
    }
    return sanitizer.sanitize(cmd, args);
  }
}
