/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.cassandra.v4_4;

import static java.util.logging.Level.FINE;

import io.opentelemetry.instrumentation.api.semconv.network.internal.SocketAddressUtil;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.SocketAddress;
import java.util.logging.Logger;
import javax.annotation.Nullable;

/**
 * Reads remote addresses from both regular and driver-shaded Netty objects.
 *
 * <p>The shaded Cassandra driver relocates Netty classes, so this code cannot refer to {@code
 * ChannelHandlerContext} or {@code Channel} by type.
 */
public class CassandraChannel {

  private static final Logger logger = Logger.getLogger(CassandraChannel.class.getName());

  private static final MethodType ACCESSOR_TYPE = MethodType.methodType(Object.class, Object.class);
  private static final MethodHandle MISSING_ACCESSOR =
      MethodHandles.dropArguments(MethodHandles.constant(Object.class, null), 0, Object.class);

  private static final ClassValue<MethodHandle> channelMethods =
      new ClassValue<MethodHandle>() {
        @Override
        protected MethodHandle computeValue(Class<?> type) {
          return createAccessor(type, "channel");
        }
      };

  private static final ClassValue<MethodHandle> remoteAddressMethods =
      new ClassValue<MethodHandle>() {
        @Override
        protected MethodHandle computeValue(Class<?> type) {
          return createAccessor(type, "remoteAddress");
        }
      };

  @Nullable
  public static SocketAddress getRemoteAddress(Object context) {
    try {
      Object channel = (Object) channelMethods.get(context.getClass()).invokeExact(context);
      if (channel == null) {
        return null;
      }
      Object remoteAddress =
          (Object) remoteAddressMethods.get(channel.getClass()).invokeExact(channel);
      if (!(remoteAddress instanceof SocketAddress)) {
        return null;
      }
      SocketAddress socketAddress = (SocketAddress) remoteAddress;
      return SocketAddressUtil.hasAddress(socketAddress) ? socketAddress : null;
    } catch (Throwable t) {
      logger.log(FINE, "Failed to read Cassandra channel remote address", t);
      return null;
    }
  }

  private static MethodHandle createAccessor(Class<?> type, String name) {
    // A public method declared by a package-private implementation is not accessible through
    // publicLookup(). Resolve the method from a public interface to get an accessible declaring
    // type.
    try {
      Method method = findPublicInterfaceMethod(type, name);
      if (method == null) {
        return MISSING_ACCESSOR;
      }
      return MethodHandles.publicLookup().unreflect(method).asType(ACCESSOR_TYPE);
    } catch (Throwable t) {
      logger.log(FINE, "Failed to find Cassandra channel accessor", t);
      return MISSING_ACCESSOR;
    }
  }

  @Nullable
  private static Method findPublicInterfaceMethod(Class<?> type, String name) {
    for (Class<?> interfaceType : type.getInterfaces()) {
      if (Modifier.isPublic(interfaceType.getModifiers())) {
        try {
          return interfaceType.getMethod(name);
        } catch (NoSuchMethodException ignored) {
          // Continue with the other public interfaces.
        }
      } else {
        Method method = findPublicInterfaceMethod(interfaceType, name);
        if (method != null) {
          return method;
        }
      }
    }
    Class<?> superclass = type.getSuperclass();
    if (superclass != null) {
      return findPublicInterfaceMethod(superclass, name);
    }
    return null;
  }

  private CassandraChannel() {}
}
