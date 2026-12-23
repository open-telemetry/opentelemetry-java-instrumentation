/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.mchange.v2.c3p0.ComboPooledDataSource;
import com.mchange.v2.log.MLog;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.net.URLClassLoader;
import java.sql.Connection;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;

class JdbcUtilsTest {

  @Test
  void unwrapsC3p0ConnectionsFromDifferentClassLoaders() throws Exception {
    URL[] urls = {
      ComboPooledDataSource.class.getProtectionDomain().getCodeSource().getLocation(),
      MLog.class.getProtectionDomain().getCodeSource().getLocation()
    };
    try (URLClassLoader firstLoader = new URLClassLoader(urls, Connection.class.getClassLoader());
        URLClassLoader secondLoader = new URLClassLoader(urls, Connection.class.getClassLoader())) {
      Connection firstInner = mock(Connection.class);
      Connection secondInner = mock(Connection.class);
      when(firstInner.unwrap(Connection.class)).thenThrow(new SQLException("Not supported"));
      when(secondInner.unwrap(Connection.class)).thenThrow(new SQLException("Not supported"));
      Connection first = newC3p0Connection(firstLoader, firstInner);
      Connection second = newC3p0Connection(secondLoader, secondInner);

      assertThat(first.getClass().getName()).isEqualTo(second.getClass().getName());
      assertThat(first.getClass()).isNotSameAs(second.getClass());
      assertThat(JdbcUtils.unwrapConnection(first)).isSameAs(firstInner);
      assertThat(JdbcUtils.unwrapConnection(second)).isSameAs(secondInner);
      assertThat(JdbcUtils.unwrapConnection(first)).isSameAs(firstInner);
      assertThat(JdbcUtils.unwrapConnection(second)).isSameAs(secondInner);
    }
  }

  private static Connection newC3p0Connection(ClassLoader loader, Connection inner)
      throws ReflectiveOperationException {
    Constructor<? extends Connection> constructor =
        loader
            .loadClass("com.mchange.v2.c3p0.impl.NewProxyConnection")
            .asSubclass(Connection.class)
            .getDeclaredConstructor(Connection.class);
    constructor.setAccessible(true);
    return constructor.newInstance(inner);
  }
}
