/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.jdbc.internal;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.instrumentation.jdbc.TestConnection;
import io.opentelemetry.instrumentation.test.utils.GcUtils;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.sql.Connection;
import java.time.Duration;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.description.modifier.FieldManifestation;
import net.bytebuddy.description.modifier.Visibility;
import net.bytebuddy.dynamic.loading.ClassLoadingStrategy;
import net.bytebuddy.dynamic.scaffold.subclass.ConstructorStrategy;
import net.bytebuddy.implementation.FieldAccessor;
import net.bytebuddy.implementation.FixedValue;
import net.bytebuddy.implementation.MethodCall;
import org.junit.jupiter.api.Test;

class JdbcUtilsTest {

  @Test
  void unwrapsC3p0ConnectionsFromDifferentClassLoaders() throws ReflectiveOperationException {
    Connection firstInner = new ConnectionWithoutUnwrap();
    Connection secondInner = new ConnectionWithoutUnwrap();
    Connection first = c3p0ProxyConstructor().newInstance(firstInner);
    Connection second = c3p0ProxyConstructor().newInstance(secondInner);

    assertThat(first.getClass().getClassLoader()).isNotSameAs(second.getClass().getClassLoader());
    assertThat(JdbcUtils.unwrapConnection(first)).isSameAs(firstInner);
    assertThat(JdbcUtils.unwrapConnection(second)).isSameAs(secondInner);
  }

  @Test
  void doesNotRetainC3p0ClassLoader() throws Exception {
    WeakReference<ClassLoader> loader = unwrapInDisposableClassLoader();

    GcUtils.awaitGc(loader, Duration.ofSeconds(10));
  }

  @Test
  void triesJdbcUnwrapAfterFallbackForAnotherInstance() throws ReflectiveOperationException {
    Constructor<? extends Connection> proxyConstructor = c3p0ProxyConstructor();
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

  private static WeakReference<ClassLoader> unwrapInDisposableClassLoader()
      throws ReflectiveOperationException {
    Connection inner = new ConnectionWithoutUnwrap();
    Connection connection = c3p0ProxyConstructor().newInstance(inner);
    assertThat(JdbcUtils.unwrapConnection(connection)).isSameAs(inner);
    return new WeakReference<>(connection.getClass().getClassLoader());
  }

  private static Constructor<? extends Connection> c3p0ProxyConstructor()
      throws NoSuchMethodException {
    // Model the legacy proxy without depending on the c3p0 version or its logger initialization.
    return new ByteBuddy()
        .subclass(TestConnection.class, ConstructorStrategy.Default.NO_CONSTRUCTORS)
        .name("com.mchange.v2.c3p0.impl.NewProxyConnection")
        .defineField("inner", Connection.class, Visibility.PRIVATE, FieldManifestation.FINAL)
        .defineConstructor(Visibility.PUBLIC)
        .withParameters(Connection.class)
        .intercept(
            MethodCall.invoke(TestConnection.class.getConstructor())
                .andThen(FieldAccessor.ofField("inner").setsArgumentAt(0)))
        .method(named("isWrapperFor"))
        .intercept(FixedValue.value(true))
        .method(named("unwrap"))
        .intercept(
            MethodCall.invoke(Connection.class.getMethod("unwrap", Class.class))
                .onField("inner")
                .withAllArguments())
        .make()
        .load(TestConnection.class.getClassLoader(), ClassLoadingStrategy.Default.CHILD_FIRST)
        .getLoaded()
        .getConstructor(Connection.class);
  }

  private static final class ConnectionWithoutUnwrap extends TestConnection {
    @Override
    public <T> T unwrap(Class<T> iface) {
      throw new AbstractMethodError();
    }
  }
}
