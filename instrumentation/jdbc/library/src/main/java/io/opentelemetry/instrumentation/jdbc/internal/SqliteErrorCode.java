/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static java.util.logging.Level.FINE;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.sql.SQLException;
import java.util.logging.Logger;
import javax.annotation.Nullable;

final class SqliteErrorCode {

  private static final Logger logger = Logger.getLogger(SqliteErrorCode.class.getName());

  private static final ClassValue<SqliteErrorCode> accessors =
      new ClassValue<SqliteErrorCode>() {
        @Override
        @Nullable
        protected SqliteErrorCode computeValue(Class<?> type) {
          // Match Xerial's SQLiteException and its subclasses without loading the optional driver.
          for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current.getName().equals("org.sqlite.SQLiteException")) {
              try {
                Method getResultCode = current.getMethod("getResultCode");
                return new SqliteErrorCode(
                    getResultCode, getResultCode.getReturnType().getField("code"));
              } catch (ReflectiveOperationException | SecurityException | LinkageError e) {
                logger.log(FINE, "Unable to find the SQLite extended result code accessor", e);
                return null;
              }
            }
          }
          return null;
        }
      };

  private final Method getResultCode;
  private final Field code;

  private SqliteErrorCode(Method getResultCode, Field code) {
    this.getResultCode = getResultCode;
    this.code = code;
  }

  static int get(SQLException exception) {
    SqliteErrorCode accessor = accessors.get(exception.getClass());
    if (accessor != null) {
      try {
        int resultCode = accessor.code.getInt(accessor.getResultCode.invoke(exception));
        if (resultCode > 0) {
          return resultCode;
        }
      } catch (ReflectiveOperationException e) {
        logger.log(FINE, "Unable to read the SQLite extended result code", e);
      }
    }

    int errorCode = exception.getErrorCode();
    // Xerial masks the -1 UNKNOWN_ERROR sentinel to 255 in SQLException.getErrorCode().
    return errorCode == 255 ? 0 : Math.max(0, errorCode);
  }
}
