/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.thrift.v0_13;

import java.net.Socket;
import java.net.SocketAddress;
import javax.annotation.Nullable;

public final class ThriftRequest {

  @Nullable private final String methodName;
  @Nullable private final String serviceName;
  @Nullable private final SocketAddress localAddress;
  @Nullable private final SocketAddress remoteAddress;

  public ThriftRequest(
      @Nullable String methodName, @Nullable String serviceName, @Nullable Socket socket) {
    this(
        methodName,
        serviceName,
        socket != null ? socket.getLocalSocketAddress() : null,
        socket != null ? socket.getRemoteSocketAddress() : null);
  }

  public ThriftRequest(
      @Nullable String methodName,
      @Nullable String serviceName,
      @Nullable SocketAddress localAddress,
      @Nullable SocketAddress remoteAddress) {
    this.methodName = methodName;
    this.serviceName = serviceName;
    this.localAddress = localAddress;
    this.remoteAddress = remoteAddress;
  }

  @Nullable
  public String getMethodName() {
    return methodName;
  }

  @Nullable
  public String getServiceName() {
    return serviceName;
  }

  @Nullable
  public SocketAddress getLocalAddress() {
    return localAddress;
  }

  @Nullable
  public SocketAddress getRemoteAddress() {
    return remoteAddress;
  }
}
