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

  private static final String STATUS_RPC_EXCEPTION = "org.apache.dubbo.rpc.StatusRpcException";

  private static final ClassValue<Method> statusAccessors =
      new ClassValue<Method>() {
        @Override
        @Nullable
        protected Method computeValue(Class<?> type) {
          return findStatusMethod(type);
        }
      };

  private static final ClassValue<Field> statusCodeFields =
      new ClassValue<Field>() {
        @Override
        @Nullable
        protected Field computeValue(Class<?> type) {
          return findField(type, "code");
        }
      };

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
    Method getStatus = statusAccessors.get(error.getClass());
    if (getStatus == null || !getStatus.getDeclaringClass().isInstance(error)) {
      return null;
    }
    try {
      Object status = getStatus.invoke(error);
      Field code = statusCodeFields.get(getStatus.getReturnType());
      if (status == null || code == null) {
        return null;
      }
      Object statusCode = code.get(status);
      return statusCode instanceof Enum ? ((Enum<?>) statusCode).name() : null;
    } catch (ReflectiveOperationException | RuntimeException ignored) {
      return null;
    }
  }

  @Nullable
  private static Method findStatusMethod(Class<?> exceptionType) {
    try {
      Class<?> type = Class.forName(STATUS_RPC_EXCEPTION, false, exceptionType.getClassLoader());
      return type.getMethod("getStatus");
    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
      return null;
    }
  }

  @Nullable
  private static Field findField(Class<?> type, String fieldName) {
    try {
      return type.getField(fieldName);
    } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
      return null;
    }
  }

  private DubboRpcStatus() {}
}
