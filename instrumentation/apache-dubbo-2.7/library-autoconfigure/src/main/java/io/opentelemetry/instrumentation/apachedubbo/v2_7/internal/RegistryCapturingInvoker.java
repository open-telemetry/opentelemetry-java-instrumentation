/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7.internal;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import javax.annotation.Nullable;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;

/**
 * Wraps a Dubbo invoker to publish the consumer registry address for the current thread while the
 * delegate chain runs (for example into the Dubbo consumer protocol filter chain).
 *
 * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
 * at any time.
 */
final class RegistryCapturingInvoker implements InvocationHandler {

  // ClusterInvoker was introduced in Dubbo 2.7.8. It does not exist in Dubbo 2.7.0 through
  // 2.7.7, which this module supports using a 2.7.0 compile-time dependency. Load the interface
  // reflectively to avoid linking against it when instrumenting Dubbo 2.7.0 through 2.7.7.
  private final Invoker<?> delegate;
  @Nullable private final String registryAddress;

  static <T> Invoker<T> wrap(Invoker<T> delegate, @Nullable String registryAddress) {
    Class<?> clusterInvokerClass = getClusterInvokerClass(delegate);
    Class<?> proxyInterface =
        clusterInvokerClass != null && clusterInvokerClass.isInstance(delegate)
            ? clusterInvokerClass
            : Invoker.class;

    return createProxy(delegate, registryAddress, proxyInterface);
  }

  private RegistryCapturingInvoker(Invoker<?> delegate, @Nullable String registryAddress) {
    this.delegate = delegate;
    this.registryAddress = registryAddress;
  }

  @Nullable
  private static Class<?> getClusterInvokerClass(Invoker<?> delegate) {
    try {
      return Class.forName(
          "org.apache.dubbo.rpc.cluster.ClusterInvoker",
          false,
          delegate.getClass().getClassLoader());
    } catch (ClassNotFoundException | LinkageError ignored) {
      return null;
    }
  }

  // proxyInterface is either Invoker or ClusterInvoker, which extends Invoker<T>
  @SuppressWarnings("unchecked")
  private static <T> Invoker<T> createProxy(
      Invoker<T> delegate, @Nullable String registryAddress, Class<?> proxyInterface) {
    return (Invoker<T>)
        Proxy.newProxyInstance(
            proxyInterface.getClassLoader(),
            new Class<?>[] {proxyInterface},
            new RegistryCapturingInvoker(delegate, registryAddress));
  }

  @Override
  @Nullable
  public Object invoke(Object proxy, Method method, @Nullable Object[] args) throws Throwable {
    if (method.getDeclaringClass() == Object.class) {
      String methodName = method.getName();
      // Preserve identity-based Object method behavior. Forwarding equals to a delegate that
      // inherits Object.equals would make proxy.equals(proxy) return false.
      if (methodName.equals("equals")
          && method.getParameterCount() == 1
          && method.getReturnType() == boolean.class) {
        return args != null && proxy == args[0];
      }
      if (methodName.equals("hashCode")
          && method.getParameterCount() == 0
          && method.getReturnType() == int.class) {
        return System.identityHashCode(proxy);
      }
      if (methodName.equals("toString")
          && method.getParameterCount() == 0
          && method.getReturnType() == String.class) {
        return RegistryCapturingInvoker.class.getName()
            + "@"
            + Integer.toHexString(System.identityHashCode(proxy));
      }
    }
    if (args != null && isInvokerInvoke(method)) {
      return invokeWithRegistryAddress(delegate, (Invocation) args[0], registryAddress);
    }
    return invokeDelegate(method, args);
  }

  static Result invokeWithRegistryAddress(
      Invoker<?> delegate, Invocation invocation, @Nullable String registryAddress) {
    String previous = DubboRegistryUtil.pushCapturedRegistryAddress(registryAddress);
    try {
      return delegate.invoke(invocation);
    } finally {
      DubboRegistryUtil.restoreCapturedRegistryAddress(previous);
    }
  }

  private static boolean isInvokerInvoke(Method method) {
    return method.getName().equals("invoke")
        && method.getParameterCount() == 1
        && method.getParameterTypes()[0] == Invocation.class;
  }

  @Nullable
  private Object invokeDelegate(Method method, @Nullable Object[] args) throws Throwable {
    try {
      return method.invoke(delegate, args);
    } catch (InvocationTargetException e) {
      throw e.getCause();
    }
  }
}
