/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.opentelemetry.instrumentation.jdbc.TestConnection;
import java.lang.reflect.Constructor;
import java.sql.Connection;
import org.junit.jupiter.api.Test;

class JdbcUtilsTest {

  @Test
  void triesJdbcUnwrapAfterFallbackForAnotherInstance() throws ReflectiveOperationException {
    String proxyClassName = "com.mchange.v2.c3p0.impl.NewProxyConnection";
    assumeTrue(
        JdbcUtilsTest.class.getResource('/' + proxyClassName.replace('.', '/') + ".class") != null,
        "Requires the legacy c3p0 NewProxyConnection");
    Constructor<? extends Connection> proxyConstructor =
        Class.forName(proxyClassName)
            .asSubclass(Connection.class)
            .getDeclaredConstructor(Connection.class);
    proxyConstructor.setAccessible(true);

    Connection failingInner =
        new TestConnection() {
          @Override
          public <T> T unwrap(Class<T> iface) {
            throw new AbstractMethodError();
          }
        };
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
