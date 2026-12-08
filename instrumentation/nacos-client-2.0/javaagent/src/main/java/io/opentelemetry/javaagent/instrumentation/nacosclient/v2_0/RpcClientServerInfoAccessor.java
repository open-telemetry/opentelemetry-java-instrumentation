/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.nacosclient.v2_0;

import com.alibaba.nacos.common.remote.client.RpcClient;

public class RpcClientServerInfoAccessor {

  private RpcClientServerInfoAccessor() {}

  /**
   * Returns the gRPC address of the connection the client currently uses. The current server holds
   * the main server port; Nacos connects to that port plus {@link RpcClient#rpcPortOffset()}.
   */
  public static String resolvePeer(RpcClient rpcClient) {
    RpcClient.ServerInfo serverInfo = rpcClient.getCurrentServer();
    if (serverInfo == null) {
      return "unknown";
    }
    String host = serverInfo.getServerIp();
    if (host.indexOf(':') >= 0 && !host.startsWith("[")) {
      host = "[" + host + "]";
    }
    return host + ":" + (serverInfo.getServerPort() + rpcClient.rpcPortOffset());
  }
}
