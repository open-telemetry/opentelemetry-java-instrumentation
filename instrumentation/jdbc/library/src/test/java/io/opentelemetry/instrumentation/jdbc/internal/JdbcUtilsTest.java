/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.mchange.v2.c3p0.ComboPooledDataSource;
import com.mchange.v2.log.MLog;
import io.opentelemetry.instrumentation.jdbc.TestConnection;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.net.URL;
import java.net.URLClassLoader;
import java.sql.Connection;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

// The isolated c3p0 loader and constructor lookup follow the fixture in:
// https://github.com/open-telemetry/opentelemetry-java-instrumentation/blob/ebb4a50dd275ca4f6554d9a8476c9c7cfc63cee4/instrumentation/jdbc/library/src/test/java/io/opentelemetry/instrumentation/jdbc/internal/JdbcUtilsTest.java
class JdbcUtilsTest {

  private static final String NEW_PROXY_CONNECTION = "com.mchange.v2.c3p0.impl.NewProxyConnection";
  private static final Duration TIMEOUT = Duration.ofSeconds(10);

  @BeforeEach
  void requiresLegacyC3p0() {
    String classResource = '/' + NEW_PROXY_CONNECTION.replace('.', '/') + ".class";
    assumeTrue(
        ComboPooledDataSource.class.getResource(classResource) != null,
        "Requires the legacy c3p0 NewProxyConnection");
  }

  @Test
  void unwrapsC3p0ConnectionsFromDifferentClassLoaders() throws Exception {
    try (URLClassLoader firstLoader = newC3p0ClassLoader();
        URLClassLoader secondLoader = newC3p0ClassLoader()) {
      Connection firstInner = new ConnectionWithoutUnwrap();
      Connection secondInner = new ConnectionWithoutUnwrap();
      Connection first = c3p0ProxyConstructor(firstLoader).newInstance(firstInner);
      Connection second = c3p0ProxyConstructor(secondLoader).newInstance(secondInner);

      assertThat(first.getClass().getClassLoader()).isNotSameAs(second.getClass().getClassLoader());
      assertThat(JdbcUtils.unwrapConnection(first)).isSameAs(firstInner);
      assertThat(JdbcUtils.unwrapConnection(second)).isSameAs(secondInner);
    }
  }

  @Test
  void doesNotRetainC3p0ClassLoader() throws Exception {
    WeakReference<ClassLoader> loader = unwrapInDisposableClassLoader();

    GcUtils.awaitGc(loader, TIMEOUT);
  }

  @Test
  void triesJdbcUnwrapAfterFallbackForAnotherInstance() throws Exception {
    try (URLClassLoader loader = newC3p0ClassLoader()) {
      Constructor<? extends Connection> proxyConstructor = c3p0ProxyConstructor(loader);
      Connection failingInner = new ConnectionWithoutUnwrap();
      Connection underlying = new TestConnection();
      Connection wrappingInner =
          new TestConnection() {
            @Override
            public <T> T unwrap(Class<T> iface) {
              return iface.cast(underlying);
            }
          };

      assertThat(JdbcUtils.unwrapConnection(proxyConstructor.newInstance(failingInner)))
          .isSameAs(failingInner);
      assertThat(JdbcUtils.unwrapConnection(proxyConstructor.newInstance(wrappingInner)))
          .isSameAs(underlying);
    }
  }

  private static WeakReference<ClassLoader> unwrapInDisposableClassLoader() throws Exception {
    try (URLClassLoader loader = newC3p0ClassLoader()) {
      Connection inner = new ConnectionWithoutUnwrap();
      Connection connection = c3p0ProxyConstructor(loader).newInstance(inner);
      assertThat(JdbcUtils.unwrapConnection(connection)).isSameAs(inner);
      return new WeakReference<>(connection.getClass().getClassLoader());
    }
  }

  private static URLClassLoader newC3p0ClassLoader() {
    URL[] urls = {
      ComboPooledDataSource.class.getProtectionDomain().getCodeSource().getLocation(),
      MLog.class.getProtectionDomain().getCodeSource().getLocation()
    };
    return new URLClassLoader(urls, Connection.class.getClassLoader());
  }

  private static Constructor<? extends Connection> c3p0ProxyConstructor(ClassLoader loader)
      throws ReflectiveOperationException, InterruptedException {
    Class<? extends Connection> proxyClass =
        Class.forName(NEW_PROXY_CONNECTION, true, loader).asSubclass(Connection.class);
    // The logger's asynchronous startup still needs to load classes from the isolated loader.
    for (Thread thread : Thread.getAllStackTraces().keySet()) {
      if (thread.getClass().getClassLoader() == loader
          && thread.getName().equals("MLog-Init-Reporter")) {
        thread.join(TIMEOUT.toMillis());
        assertThat(thread.isAlive()).isFalse();
      }
    }

    Constructor<? extends Connection> constructor =
        proxyClass.getDeclaredConstructor(Connection.class);
    constructor.setAccessible(true);
    return constructor;
  }

  private static final class ConnectionWithoutUnwrap extends TestConnection {
    @Override
    public <T> T unwrap(Class<T> iface) {
      throw new AbstractMethodError();
    }
  }
}
