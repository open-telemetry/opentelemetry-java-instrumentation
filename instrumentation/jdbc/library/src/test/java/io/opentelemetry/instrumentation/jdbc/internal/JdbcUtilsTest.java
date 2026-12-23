/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mchange.v2.c3p0.ComboPooledDataSource;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.net.URLClassLoader;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class JdbcUtilsTest {

  @Test
  void unwrapsC3p0ConnectionsFromDifferentClassLoaders() throws Exception {
    try (URLClassLoader firstLoader = c3p0ClassLoader();
        URLClassLoader secondLoader = c3p0ClassLoader()) {
      Connection firstInner = connectionWithoutUnwrap();
      Connection secondInner = connectionWithoutUnwrap();
      Connection first = c3p0Connection(firstLoader, firstInner);
      Connection second = c3p0Connection(secondLoader, secondInner);

      assertThat(first.getClass()).isNotSameAs(second.getClass());
      assertThat(JdbcUtils.unwrapConnection(first)).isSameAs(firstInner);
      assertThat(JdbcUtils.unwrapConnection(second)).isSameAs(secondInner);
      assertThat(JdbcUtils.unwrapConnection(first)).isSameAs(firstInner);
    }
  }

  @Test
  void doesNotRetainC3p0ClassLoader() throws Exception {
    WeakReference<ClassLoader> loader = unwrapInDisposableClassLoader();

    GcUtils.awaitGc(loader, Duration.ofSeconds(10));
    assertThat(loader.get()).isNull();
  }

  private static WeakReference<ClassLoader> unwrapInDisposableClassLoader() throws Exception {
    try (URLClassLoader loader = c3p0ClassLoader()) {
      Connection inner = connectionWithoutUnwrap();
      Connection connection = c3p0Connection(loader, inner);
      assertThat(JdbcUtils.unwrapConnection(connection)).isSameAs(inner);
      return new WeakReference<>(loader);
    }
  }

  private static Connection connectionWithoutUnwrap() throws SQLException {
    Connection connection = mock(Connection.class);
    when(connection.isWrapperFor(Connection.class)).thenThrow(new AbstractMethodError());
    return connection;
  }

  private static Connection c3p0Connection(ClassLoader loader, Connection inner) throws Exception {
    Class<?> type = loader.loadClass("com.mchange.v2.c3p0.impl.NewProxyConnection");
    Constructor<?> constructor = type.getDeclaredConstructor(Connection.class);
    constructor.setAccessible(true);
    return (Connection) constructor.newInstance(inner);
  }

  private static URLClassLoader c3p0ClassLoader() {
    URL location = ComboPooledDataSource.class.getProtectionDomain().getCodeSource().getLocation();
    return new URLClassLoader(new URL[] {location}, JdbcUtilsTest.class.getClassLoader()) {
      @Override
      protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        if (name.equals("com.mchange.v2.c3p0.impl.NewProxyConnection")
            || name.startsWith("com.mchange.v2.c3p0.impl.NewProxyConnection$")) {
          synchronized (getClassLoadingLock(name)) {
            Class<?> type = findLoadedClass(name);
            if (type == null) {
              type = findClass(name);
            }
            if (resolve) {
              resolveClass(type);
            }
            return type;
          }
        }
        return super.loadClass(name, resolve);
      }
    };
  }
}
