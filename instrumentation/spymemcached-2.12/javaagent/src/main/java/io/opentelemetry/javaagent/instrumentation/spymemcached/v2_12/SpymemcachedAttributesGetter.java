/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spymemcached.v2_12;

import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientAttributesGetter;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.semconv.incubating.DbIncubatingAttributes.DbSystemNameIncubatingValues;
import java.net.SocketAddress;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import javax.annotation.Nullable;
import net.spy.memcached.ops.OperationErrorType;
import net.spy.memcached.ops.OperationException;
import net.spy.memcached.ops.OperationStatus;
import net.spy.memcached.ops.StatusCode;

class SpymemcachedAttributesGetter
    implements DbClientAttributesGetter<SpymemcachedRequest, Object> {

  @Override
  public String getDbSystemName(SpymemcachedRequest spymemcachedRequest) {
    return DbSystemNameIncubatingValues.MEMCACHED;
  }

  @Override
  @Nullable
  public String getDbNamespace(SpymemcachedRequest spymemcachedRequest) {
    return null;
  }

  @Override
  public String getDbQueryText(SpymemcachedRequest spymemcachedRequest) {
    return spymemcachedRequest.getQueryText();
  }

  @Override
  public String getDbOperationName(SpymemcachedRequest spymemcachedRequest) {
    return spymemcachedRequest.getStableOperationName();
  }

  @Override
  @Nullable
  public String getDbResponseStatusCode(
      SpymemcachedRequest request, @Nullable Object response, @Nullable Throwable error) {
    OperationStatus status = SpymemcachedSingletons.getResponseStatus(response);
    StatusCode code = status != null ? status.getStatusCode() : null;
    return code == null ? null : code.name();
  }

  /**
   * Prefer a failing operation status, then the client's CLIENT or SERVER category. GENERAL and
   * unknown categories retain the exception class name.
   */
  @Override
  @Nullable
  public String getErrorType(
      SpymemcachedRequest request, @Nullable Object response, @Nullable Throwable error) {
    if (error == null || error instanceof OperationException) {
      if (response instanceof Future && ((Future<?>) response).isCancelled()) {
        return error == null ? null : error.getClass().getName();
      }
      String errorStatusCode = getErrorStatusCode(response);
      if (errorStatusCode != null || error == null) {
        return errorStatusCode;
      }
    }

    return getExceptionErrorType(request, response, error);
  }

  private static String getExceptionErrorType(
      SpymemcachedRequest request, @Nullable Object response, Throwable error) {
    Throwable failure = error;
    // mutateWithDefault wraps the failed add's ExecutionException without exposing its future.
    if (response == null
        && error.getClass() == RuntimeException.class
        && error.getCause() instanceof ExecutionException
        && (request.getOperationName().equals("incr")
            || request.getOperationName().equals("decr"))) {
      failure = error.getCause().getCause();
    }
    if (failure instanceof OperationException) {
      OperationErrorType type = ((OperationException) failure).getType();
      if (type == OperationErrorType.CLIENT || type == OperationErrorType.SERVER) {
        return type.name();
      }
    }
    return error.getClass().getName();
  }

  @Nullable
  private static String getErrorStatusCode(@Nullable Object response) {
    OperationStatus status = SpymemcachedSingletons.getResponseStatus(response);
    if (status == null) {
      return null;
    }
    StatusCode code = status.getStatusCode();
    if (code == null || status.isSuccess()) {
      return null;
    }
    switch (code) {
      case SUCCESS:
      case ERR_NOT_FOUND:
      case ERR_EXISTS:
      case ERR_NOT_STORED:
      case CANCELLED:
        return null;
      default:
        return code.name();
    }
  }

  @Override
  @Nullable
  public SocketAddress getNetworkPeerSocketAddress(
      SpymemcachedRequest spymemcachedRequest, @Nullable Object response) {
    return spymemcachedRequest.getHandlingNodeAddress();
  }

  @Override
  @Nullable
  public String getServerAddress(SpymemcachedRequest spymemcachedRequest) {
    ServerTarget target = spymemcachedRequest.getServerTarget();
    return target == null ? null : target.getAddress();
  }

  @Override
  @Nullable
  public Integer getServerPort(SpymemcachedRequest spymemcachedRequest) {
    ServerTarget target = spymemcachedRequest.getServerTarget();
    return target == null ? null : target.getPort();
  }
}
