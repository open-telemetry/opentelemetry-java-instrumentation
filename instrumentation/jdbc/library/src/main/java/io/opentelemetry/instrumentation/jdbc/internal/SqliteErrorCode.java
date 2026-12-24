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

  // A shared driver class can outlive this helper's loader. Cache only the reflective members.
  private static final ClassValue<Method> resultCodeMethods =
      new ClassValue<Method>() {
        @Override
        @Nullable
        protected Method computeValue(Class<?> type) {
          // Match Xerial's SQLiteException and its subclasses without loading the optional driver.
          for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current.getName().equals("org.sqlite.SQLiteException")) {
              try {
                return current.getMethod("getResultCode");
              } catch (ReflectiveOperationException | SecurityException | LinkageError e) {
                logger.log(FINE, "Unable to find the SQLite extended result code accessor", e);
                return null;
              }
            }
          }
          return null;
        }
      };

  private static final ClassValue<Field> codeFields =
      new ClassValue<Field>() {
        @Override
        @Nullable
        protected Field computeValue(Class<?> type) {
          try {
            return type.getField("code");
          } catch (ReflectiveOperationException | SecurityException | LinkageError e) {
            logger.log(FINE, "Unable to find the SQLite extended result code field", e);
            return null;
          }
        }
      };

  static int get(SQLException exception) {
    Method getResultCode = resultCodeMethods.get(exception.getClass());
    if (getResultCode != null) {
      Field code = codeFields.get(getResultCode.getReturnType());
      if (code != null) {
        try {
          int resultCode = code.getInt(getResultCode.invoke(exception));
          if (resultCode > 0) {
            return resultCode;
          }
        } catch (ReflectiveOperationException e) {
          logger.log(FINE, "Unable to read the SQLite extended result code", e);
        }
      }
    }

    int errorCode = exception.getErrorCode();
    // Xerial masks the -1 UNKNOWN_ERROR sentinel to 255 in SQLException.getErrorCode().
    return errorCode == 255 ? 0 : Math.max(0, errorCode);
  }

  private SqliteErrorCode() {}
}
