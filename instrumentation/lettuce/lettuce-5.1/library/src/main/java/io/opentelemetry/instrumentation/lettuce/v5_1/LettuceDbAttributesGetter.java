/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.lettuce.v5_1;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientAttributesGetter;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.RedisServerTarget;
import java.net.InetSocketAddress;
import javax.annotation.Nullable;

final class LettuceDbAttributesGetter
    implements DbClientAttributesGetter<LettuceRequest, LettuceResponse> {

  // copied from DbIncubatingAttributes.DbSystemNameIncubatingValues
  private static final String REDIS = "redis";

  @Override
  public String getDbSystemName(LettuceRequest request) {
    return REDIS;
  }

  @Nullable
  @Override
  public String getDbNamespace(LettuceRequest request) {
    Long databaseIndex = request.getDatabaseIndex();
    return databaseIndex != null ? String.valueOf(databaseIndex) : null;
  }

  @Nullable
  @Override
  public String getDbQueryText(LettuceRequest request) {
    return request.getStatement();
  }

  @Nullable
  @Override
  public String getDbOperationName(LettuceRequest request) {
    return request.getCommand();
  }

  @Nullable
  @Override
  public String getDbResponseStatusCode(
      LettuceRequest request, @Nullable LettuceResponse response, @Nullable Throwable error) {
    return response == null ? null : response.getErrorCode();
  }

  @Nullable
  @Override
  public String getErrorType(
      LettuceRequest request, @Nullable LettuceResponse response, @Nullable Throwable error) {
    if (response != null) {
      String errorCode = response.getErrorCode();
      if (errorCode != null) {
        return errorCode;
      }
      // Older Lettuce tracing can report a failure without exposing its exception.
      if (response.isFailed() && error == null) {
        return "_OTHER";
      }
    }
    return error == null ? null : error.getClass().getName();
  }

  @Nullable
  @Override
  public String getServerAddress(LettuceRequest request) {
    RedisServerTarget target = request.getServerTarget();
    return target == null ? null : target.getAddress();
  }

  @Nullable
  @Override
  public Integer getServerPort(LettuceRequest request) {
    RedisServerTarget target = request.getServerTarget();
    return target == null ? null : target.getPort();
  }

  @Nullable
  @Override
  public InetSocketAddress getNetworkPeerSocketAddress(
      LettuceRequest request, @Nullable LettuceResponse unused) {
    return request.getPeerAddress();
  }
}
