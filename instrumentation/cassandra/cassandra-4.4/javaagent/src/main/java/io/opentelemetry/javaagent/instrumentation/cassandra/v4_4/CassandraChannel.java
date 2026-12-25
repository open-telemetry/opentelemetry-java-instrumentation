/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.cassandra.v4_4;

import static java.util.logging.Level.FINE;

import io.opentelemetry.instrumentation.api.semconv.network.internal.SocketAddressUtil;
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

  private static final ClassValue<Method> channelMethods =
      new ClassValue<Method>() {
        @Nullable
        @Override
        protected Method computeValue(Class<?> type) {
          return findPublicInterfaceMethod(type, "channel");
        }
      };

  private static final ClassValue<Method> remoteAddressMethods =
      new ClassValue<Method>() {
        @Nullable
        @Override
        protected Method computeValue(Class<?> type) {
          return findPublicInterfaceMethod(type, "remoteAddress");
        }
      };

  @Nullable
  public static SocketAddress getRemoteAddress(Object context) {
    try {
      Method channelMethod = channelMethods.get(context.getClass());
      if (channelMethod == null) {
        return null;
      }
      Object channel = channelMethod.invoke(context);
      if (channel == null) {
        return null;
      }
      Method remoteAddressMethod = remoteAddressMethods.get(channel.getClass());
      if (remoteAddressMethod == null) {
        return null;
      }
      Object remoteAddress = remoteAddressMethod.invoke(channel);
      if (!(remoteAddress instanceof SocketAddress)) {
        return null;
      }
      SocketAddress socketAddress = (SocketAddress) remoteAddress;
      return SocketAddressUtil.hasAddress(socketAddress) ? socketAddress : null;
    } catch (Throwable t) {
      logger.log(FINE, "Failed to get the Cassandra channel remote address", t);
      return null;
    }
  }

  @Nullable
  private static Method findPublicInterfaceMethod(Class<?> type, String name) {
    // A public method declared by a package-private implementation is not accessible through
    // reflection. Resolve the method from a public interface to get an accessible declaring type.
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
