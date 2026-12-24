/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static java.util.logging.Level.FINE;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.sql.SQLException;
import java.util.logging.Logger;
import javax.annotation.Nullable;

final class SqliteErrorCode {

  private static final Logger logger = Logger.getLogger(SqliteErrorCode.class.getName());

  // ClassValue stores the handle on the driver's exception class, which may be shared
  // across deployments. The handle must not retain this helper's class loader.
  private static final ClassValue<MethodHandle> extendedCodeGetters =
      new ClassValue<MethodHandle>() {
        @Override
        @Nullable
        protected MethodHandle computeValue(Class<?> type) {
          // Match Xerial's SQLiteException and its subclasses without loading the optional driver.
          for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current.getName().equals("org.sqlite.SQLiteException")) {
              return findExtendedCodeGetter(current);
            }
          }
          return null;
        }
      };

  static int get(SQLException exception) {
    MethodHandle getter = extendedCodeGetters.get(exception.getClass());
    if (getter != null) {
      try {
        int resultCode = (int) getter.invoke(exception);
        if (resultCode > 0) {
          return resultCode;
        }
      } catch (Throwable t) {
        logger.log(FINE, "Unable to read the SQLite extended result code", t);
      }
    }

    int errorCode = exception.getErrorCode();
    // Xerial masks the -1 UNKNOWN_ERROR sentinel to 255 in SQLException.getErrorCode().
    return errorCode == 255 ? 0 : Math.max(0, errorCode);
  }

  @Nullable
  private static MethodHandle findExtendedCodeGetter(Class<?> exceptionType) {
    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
    try {
      Method getResultCode = exceptionType.getMethod("getResultCode");
      return MethodHandles.filterReturnValue(
          lookup.unreflect(getResultCode),
          lookup.unreflectGetter(getResultCode.getReturnType().getField("code")));
    } catch (ReflectiveOperationException | SecurityException | LinkageError e) {
      logger.log(FINE, "Unable to find the SQLite extended result code accessor", e);
      return null;
    }
  }

  private SqliteErrorCode() {}
}
