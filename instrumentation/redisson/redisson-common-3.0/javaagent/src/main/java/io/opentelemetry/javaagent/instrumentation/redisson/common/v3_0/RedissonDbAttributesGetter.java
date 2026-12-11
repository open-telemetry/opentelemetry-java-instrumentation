/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.redisson.common.v3_0;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientAttributesGetter;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.RedisServerTarget;
import io.opentelemetry.instrumentation.api.semconv.network.internal.SocketAddressUtil;
import io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues;
import java.net.SocketAddress;
import javax.annotation.Nullable;

final class RedissonDbAttributesGetter implements DbClientAttributesGetter<RedissonRequest, Void> {

  @Override
  public String getDbSystemName(RedissonRequest request) {
    return DbSystemNameIncubatingValues.REDIS;
  }

  @Nullable
  @Override
  public String getDbNamespace(RedissonRequest request) {
    Long databaseIndex = request.getDatabaseIndex();
    return databaseIndex != null ? String.valueOf(databaseIndex) : null;
  }

  @Override
  @Nullable
  public String getDbQueryText(RedissonRequest request) {
    return request.getQueryText();
  }

  @Nullable
  @Override
  public String getDbOperationName(RedissonRequest request) {
    return request.getOperationName();
  }

  @Nullable
  @Override
  public Long getDbOperationBatchSize(RedissonRequest request) {
    return request.getOperationBatchSize();
  }

  @Override
  @Nullable
  public String getDbResponseStatusCode(
      RedissonRequest request, @Nullable Void response, @Nullable Throwable error) {
    return RedissonErrorCapture.getServerErrorType(error);
  }

  @Override
  @Nullable
  public String getErrorType(
      RedissonRequest request, @Nullable Void response, @Nullable Throwable error) {
    String serverErrorType = getDbResponseStatusCode(request, response, error);
    if (serverErrorType != null) {
      return serverErrorType;
    }
    return error != null ? error.getClass().getName() : null;
  }

  @Nullable
  @Override
  public String getServerAddress(RedissonRequest request) {
    RedisServerTarget target = request.getServerTarget();
    return target != null ? target.getAddress() : null;
  }

  @Nullable
  @Override
  public Integer getServerPort(RedissonRequest request) {
    RedisServerTarget target = request.getServerTarget();
    return target != null ? target.getPort() : null;
  }

  @Override
  @Nullable
  public SocketAddress getNetworkPeerSocketAddress(RedissonRequest request, @Nullable Void unused) {
    return SocketAddressUtil.normalizeNettyUnixSocketAddress(request.getAddress());
  }
}
