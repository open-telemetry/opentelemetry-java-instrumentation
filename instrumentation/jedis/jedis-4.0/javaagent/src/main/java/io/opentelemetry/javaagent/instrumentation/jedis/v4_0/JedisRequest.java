/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v4_0;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.google.auto.value.AutoValue;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DbConfig;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.RedisCommandSanitizer;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.RedisServerTarget;
import io.opentelemetry.javaagent.instrumentation.jedis.common.JedisServerErrorContext;
import io.opentelemetry.javaagent.instrumentation.jedis.common.JedisServerErrorRequest;
import java.net.Socket;
import java.net.SocketAddress;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import redis.clients.jedis.CommandArguments;
import redis.clients.jedis.Connection;
import redis.clients.jedis.Protocol;
import redis.clients.jedis.args.Rawable;
import redis.clients.jedis.commands.ProtocolCommand;

@AutoValue
public abstract class JedisRequest implements JedisServerErrorRequest {

  private static final RedisCommandSanitizer sanitizer =
      RedisCommandSanitizer.create(
          DbConfig.isQuerySanitizationEnabled(GlobalOpenTelemetry.get(), "jedis"));
  private static final int LIMIT = 32 * 1024;

  @Nullable private SocketAddress remoteSocketAddress;
  @Nullable private Object connection;
  @Nullable private JedisServerErrorContext serverErrorContext;

  public static JedisRequest create(ProtocolCommand command, List<byte[]> args) {
    return create(null, command, args);
  }

  public static JedisRequest create(
      @Nullable Object connection, ProtocolCommand command, List<byte[]> args) {
    JedisConnectionInfo connectionInfo = getConnectionInfo(connection);
    String operationName = operationName(command);
    JedisRequest request =
        new AutoValue_JedisRequest(
            connectionInfo != null ? connectionInfo.getServerTarget() : null,
            connectionInfo != null ? connectionInfo.getDatabaseIndex() : null,
            operationName,
            sanitizer.sanitize(operationName, args),
            null);
    request.connection = connection;
    return request;
  }

  public static JedisRequest create(CommandArguments commandArguments) {
    return create(null, commandArguments);
  }

  public static JedisRequest create(
      @Nullable Object connection, CommandArguments commandArguments) {
    ProtocolCommand command = commandArguments.getCommand();
    List<byte[]> arguments = new ArrayList<>();
    boolean first = true;
    for (Rawable rawable : commandArguments) {
      if (first) {
        first = false;
        continue;
      }
      arguments.add(rawable.getRaw());
    }
    return create(connection, command, arguments);
  }

  JedisRequest withServerTarget(@Nullable RedisServerTarget target) {
    JedisRequest request =
        new AutoValue_JedisRequest(
            target, getDatabaseIndex(), getOperationName(), getQueryText(), getBatchSize());
    request.connection = connection;
    return request;
  }

  public static JedisRequest createPipeline(List<JedisRequest> requests) {
    return createBatch(requests, "PIPELINE");
  }

  public static JedisRequest createTransaction(List<JedisRequest> requests) {
    return createBatch(requests, "MULTI");
  }

  private static JedisRequest createBatch(List<JedisRequest> requests, String prefix) {
    JedisRequest first = requests.get(0);
    JedisRequest request =
        new AutoValue_JedisRequest(
            first.getServerTarget(),
            first.getDatabaseIndex(),
            batchOperationName(requests, prefix),
            pipelineQueryText(requests),
            requests.size() != 1 ? (long) requests.size() : null);
    request.remoteSocketAddress = first.getRemoteSocketAddress();
    request.connection = first.connection;
    return request;
  }

  @Nullable
  private static JedisConnectionInfo getConnectionInfo(@Nullable Object connection) {
    return connection instanceof Connection
        ? JedisSingletons.connectionInfo((Connection) connection)
        : null;
  }

  @Nullable
  public abstract RedisServerTarget getServerTarget();

  @Nullable
  public abstract Long getDatabaseIndex();

  public abstract String getOperationName();

  public abstract String getQueryText();

  @Nullable
  public abstract Long getBatchSize();

  @Override
  public void setServerErrorContext(JedisServerErrorContext context) {
    serverErrorContext = context;
  }

  public boolean isServerError(@Nullable Throwable error) {
    return error != null && serverErrorContext != null && serverErrorContext.isServerError(error);
  }

  private static String operationName(ProtocolCommand command) {
    if (command instanceof Protocol.Command) {
      return ((Protocol.Command) command).name();
    } else {
      // Protocol.Command is the only implementation in the Jedis lib as of 3.1 but this will save
      // us if that changes
      return new String(command.getRaw(), UTF_8);
    }
  }

  private static String batchOperationName(List<JedisRequest> requests, String prefix) {
    if (requests.size() == 1) {
      return requests.get(0).getOperationName();
    }
    String commonOperationName = requests.get(0).getOperationName();
    for (int i = 1; i < requests.size(); i++) {
      if (!commonOperationName.equals(requests.get(i).getOperationName())) {
        return prefix;
      }
    }
    return prefix + " " + commonOperationName;
  }

  private static String pipelineQueryText(List<JedisRequest> requests) {
    StringBuilder builder = new StringBuilder();
    for (JedisRequest request : requests) {
      String queryText = request.getQueryText();
      String separator = builder.length() == 0 ? "" : "; ";
      if (builder.length() + separator.length() + queryText.length() > LIMIT) {
        break;
      }
      builder.append(separator).append(queryText);
    }
    return builder.toString();
  }

  public void setSocket(@Nullable Socket socket) {
    if (socket != null) {
      remoteSocketAddress = socket.getRemoteSocketAddress();
    }
  }

  @Nullable
  public Object getConnection() {
    return connection;
  }

  @Nullable
  public SocketAddress getRemoteSocketAddress() {
    return remoteSocketAddress;
  }
}
