/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7;

import static java.util.logging.Level.FINE;

import io.opentelemetry.instrumentation.api.internal.CauseUnwrapper;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CompletionException;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import org.apache.dubbo.rpc.Result;

final class DubboRpcStatus {

  private static final Logger logger = Logger.getLogger(DubboRpcStatus.class.getName());

  private static final String STATUS_RPC_EXCEPTION = "org.apache.dubbo.rpc.StatusRpcException";

  // Cache only reflection objects so a shared Dubbo class cannot retain the instrumentation loader.
  private static final ClassValue<Method> statusMethods =
      new ClassValue<Method>() {
        @Override
        @Nullable
        protected Method computeValue(Class<?> type) {
          for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current.getName().equals(STATUS_RPC_EXCEPTION)) {
              try {
                return current.getMethod("getStatus");
              } catch (NoSuchMethodException ignored) {
                return null;
              } catch (RuntimeException | LinkageError e) {
                logger.log(FINE, "Failed to look up Dubbo getStatus()", e);
                return null;
              }
            }
          }
          return null;
        }
      };

  private static final ClassValue<Field> statusCodeFields =
      new ClassValue<Field>() {
        @Override
        @Nullable
        protected Field computeValue(Class<?> type) {
          try {
            return type.getField("code");
          } catch (NoSuchFieldException ignored) {
            return null;
          } catch (RuntimeException | LinkageError e) {
            logger.log(FINE, "Failed to look up Dubbo status code field", e);
            return null;
          }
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
    Method getStatus = statusMethods.get(error.getClass());
    if (getStatus == null) {
      return null;
    }
    try {
      Object status = getStatus.invoke(error);
      if (status == null) {
        return null;
      }
      Field code = statusCodeFields.get(getStatus.getReturnType());
      if (code == null) {
        return null;
      }
      Object statusCode = code.get(status);
      return statusCode instanceof Enum ? ((Enum<?>) statusCode).name() : null;
    } catch (ReflectiveOperationException | RuntimeException e) {
      logger.log(FINE, "Failed to read Dubbo status code", e);
      return null;
    }
  }

  private DubboRpcStatus() {}
}
