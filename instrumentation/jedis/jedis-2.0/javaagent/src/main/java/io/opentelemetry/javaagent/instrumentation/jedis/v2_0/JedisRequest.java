/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v2_0;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Collections.emptyList;
import static java.util.logging.Level.FINE;

import com.google.auto.value.AutoValue;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DbConfig;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.RedisCommandSanitizer;
import io.opentelemetry.instrumentation.api.semconv.network.internal.SocketAddressUtil;
import io.opentelemetry.javaagent.instrumentation.jedis.common.JedisServerErrorContext;
import io.opentelemetry.javaagent.instrumentation.jedis.common.JedisServerErrorRequest;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.Socket;
import java.net.SocketAddress;
import java.util.List;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import redis.clients.jedis.BinaryClient;
import redis.clients.jedis.Connection;
import redis.clients.jedis.Protocol;

@AutoValue
public abstract class JedisRequest implements JedisServerErrorRequest {
  private static final Logger logger = Logger.getLogger(JedisRequest.class.getName());

  private static final RedisCommandSanitizer sanitizer =
      RedisCommandSanitizer.create(
          DbConfig.isQuerySanitizationEnabled(GlobalOpenTelemetry.get(), "jedis"));
  private static final int LIMIT = 32 * 1024;
  @Nullable private SocketAddress peerAddress;
  @Nullable private JedisServerErrorContext serverErrorContext;

  @Nullable
  static JedisRequest create(Connection connection, Object command, List<byte[]> args) {
    if (command instanceof Protocol.Command) {
      return create(connection, (Protocol.Command) command, args);
    }
    // Both sendCommand advice matchers restrict this argument to Protocol.Command or
    // ProtocolCommand, so a non-enum command here implements ProtocolCommand. Its getRaw() method
    // returns the bytes Jedis sends as the command name.
    String operationName = customOperationName(command);
    return operationName != null ? create(connection, operationName, args) : null;
  }

  // only used by tests
  static JedisRequest create(Connection connection, Protocol.Command command) {
    return create(connection, command, emptyList());
  }

  // visible for testing
  static JedisRequest create(Connection connection, Protocol.Command command, List<byte[]> args) {
    return create(connection, command.name(), args);
  }

  private static JedisRequest create(
      Connection connection, String operationName, List<byte[]> args) {
    return new AutoValue_JedisRequest(
        connection, operationName, sanitizer.sanitize(operationName, args), null);
  }

  @Nullable
  private static String customOperationName(Object command) {
    try {
      return new String((byte[]) ProtocolCommandAccess.GET_RAW.invokeExact(command), UTF_8);
    } catch (Throwable t) {
      logger.log(FINE, "Unable to read Jedis protocol command", t);
      return null;
    }
  }

  public static JedisRequest createPipeline(List<JedisRequest> requests) {
    return createBatch(requests, "PIPELINE");
  }

  public static JedisRequest createTransaction(
      List<JedisRequest> requests, @Nullable SocketAddress multiPeerAddress) {
    JedisRequest request = createBatch(requests, "MULTI");
    if (request.peerAddress == null) {
      request.peerAddress = multiPeerAddress;
    }
    return request;
  }

  private static JedisRequest createBatch(List<JedisRequest> requests, String prefix) {
    JedisRequest first = requests.get(0);
    JedisRequest request =
        new AutoValue_JedisRequest(
            first.getConnection(),
            batchOperationName(requests, prefix),
            pipelineQueryText(requests),
            requests.size() != 1 ? (long) requests.size() : null);
    request.peerAddress = lastPeerAddress(requests);
    return request;
  }

  public abstract Connection getConnection();

  /**
   * Returns the index of the Redis database the connection is currently on, or {@code null} when
   * the connection does not track it.
   */
  @Nullable
  public Long getDatabaseIndex() {
    Connection connection = getConnection();
    return connection instanceof BinaryClient ? ((BinaryClient) connection).getDB() : null;
  }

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

  public void capturePeerAddress() {
    Socket socket = getConnection().getSocket();
    if (socket == null || !socket.isConnected() || socket.isClosed()) {
      return;
    }
    SocketAddress address = socket.getRemoteSocketAddress();
    if (SocketAddressUtil.hasAddress(address)) {
      peerAddress = address;
    }
  }

  @Nullable
  public SocketAddress getPeerAddress() {
    return peerAddress;
  }

  public void useLaterPeerAddress(JedisRequest request) {
    if (request.peerAddress != null) {
      peerAddress = request.peerAddress;
    }
  }

  @Nullable
  private static SocketAddress lastPeerAddress(List<JedisRequest> requests) {
    for (int i = requests.size() - 1; i >= 0; i--) {
      SocketAddress peerAddress = requests.get(i).getPeerAddress();
      if (peerAddress != null) {
        return peerAddress;
      }
    }
    return null;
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

  // Some supported versions, including Jedis 2.0.0, lack ProtocolCommand. Resolve its getRaw()
  // handle lazily on the custom-command path so enum commands can still be traced without that
  // interface; subsequent custom commands reuse the cached handle.
  private static class ProtocolCommandAccess {
    private static final MethodHandle GET_RAW = getRaw();

    private static MethodHandle getRaw() {
      try {
        Class<?> protocolCommand =
            Class.forName(
                "redis.clients.jedis.ProtocolCommand", false, Connection.class.getClassLoader());
        return MethodHandles.publicLookup()
            .findVirtual(protocolCommand, "getRaw", MethodType.methodType(byte[].class))
            .asType(MethodType.methodType(byte[].class, Object.class));
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException("Unable to access Jedis ProtocolCommand.getRaw()", e);
      }
    }
  }
}
