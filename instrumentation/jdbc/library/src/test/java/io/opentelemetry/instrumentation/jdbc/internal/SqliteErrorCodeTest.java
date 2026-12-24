/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.test.utils.GcUtils;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.sql.SQLException;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.sqlite.SQLiteErrorCode;
import org.sqlite.SQLiteException;

class SqliteErrorCodeTest {

  @Test
  void doesNotRetainHelperClassLoader() throws Exception {
    SQLiteException exception =
        new SQLiteException("test", SQLiteErrorCode.SQLITE_CONSTRAINT_UNIQUE);
    WeakReference<ClassLoader> loader = readExtendedCode(exception);

    GcUtils.awaitGc(loader, Duration.ofSeconds(10));
    assertThat(loader.get()).isNull();
    assertThat(exception.getResultCode()).isEqualTo(SQLiteErrorCode.SQLITE_CONSTRAINT_UNIQUE);
  }

  private static WeakReference<ClassLoader> readExtendedCode(SQLiteException exception)
      throws Exception {
    String helperName = SqliteErrorCode.class.getName();
    URL classes = SqliteErrorCode.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes}, SqliteErrorCodeTest.class.getClassLoader()) {
          @Override
          protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.equals(helperName) || name.startsWith(helperName + "$")) {
              synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                  loaded = findClass(name);
                }
                if (resolve) {
                  resolveClass(loaded);
                }
                return loaded;
              }
            }
            return super.loadClass(name, resolve);
          }
        }) {
      Class<?> helper = loader.loadClass(helperName);
      assertThat(helper.getClassLoader()).isSameAs(loader);
      assertThat(exception.getClass().getClassLoader()).isSameAs(loader.getParent());
      Method get = helper.getDeclaredMethod("get", SQLException.class);
      get.setAccessible(true);
      assertThat(get.invoke(null, exception)).isEqualTo(2067);
      return new WeakReference<>(loader);
    }
  }
}
