/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7;

import io.opentelemetry.instrumentation.api.internal.CauseUnwrapper;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CompletionException;
import javax.annotation.Nullable;
import org.apache.dubbo.rpc.Result;

final class DubboRpcStatus {

  private static final ClassValue<DubboRpcStatus> statusAccessors =
      new ClassValue<DubboRpcStatus>() {
        @Override
        @Nullable
        protected DubboRpcStatus computeValue(Class<?> type) {
          for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current.getName().equals("org.apache.dubbo.rpc.StatusRpcException")) {
              try {
                Method getStatus = current.getMethod("getStatus");
                return new DubboRpcStatus(getStatus, getStatus.getReturnType().getField("code"));
              } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                return null;
              }
            }
          }
          return null;
        }
      };

  private final Method getStatus;
  private final Field code;

  private DubboRpcStatus(Method getStatus, Field code) {
    this.getStatus = getStatus;
    this.code = code;
  }

  @Nullable
  static String getStatusCode(@Nullable Result response, @Nullable Throwable error) {
    String statusCode = getStatusCodeFromException(unwrap(error));
    if (statusCode == null && error == null && response != null) {
      statusCode = getStatusCodeFromException(unwrap(response.getException()));
    }
    return statusCode;
  }

  @Nullable
  static String getExceptionType(@Nullable Result response, @Nullable Throwable error) {
    Throwable exception = unwrap(error);
    if (exception == null && response != null) {
      exception = unwrap(response.getException());
    }
    return exception == null ? null : exception.getClass().getName();
  }

  static boolean isError(String statusCode, boolean isClient) {
    // Triple follows gRPC semantic conventions: all non-OK statuses are client errors,
    // but only the statuses listed below are server errors.
    // https://github.com/open-telemetry/semantic-conventions/blob/main/docs/rpc/grpc.md#spans
    if (isClient) {
      return !"OK".equals(statusCode);
    }
    return "DATA_LOSS".equals(statusCode)
        || "DEADLINE_EXCEEDED".equals(statusCode)
        || "INTERNAL".equals(statusCode)
        || "UNAVAILABLE".equals(statusCode)
        || "UNIMPLEMENTED".equals(statusCode)
        || "UNKNOWN".equals(statusCode);
  }

  @Nullable
  private static Throwable unwrap(@Nullable Throwable error) {
    return error == null
        ? null
        : CauseUnwrapper.unwrap(error, e -> e instanceof CompletionException);
  }

  @Nullable
  private static String getStatusCodeFromException(@Nullable Throwable error) {
    if (error == null) {
      return null;
    }
    DubboRpcStatus accessor = statusAccessors.get(error.getClass());
    if (accessor == null) {
      return null;
    }
    try {
      Object status = accessor.getStatus.invoke(error);
      if (status == null) {
        return null;
      }
      Object statusCode = accessor.code.get(status);
      return statusCode instanceof Enum ? ((Enum<?>) statusCode).name() : null;
    } catch (ReflectiveOperationException | RuntimeException ignored) {
      return null;
    }
  }
}
