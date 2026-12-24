/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.armeria.v1_3.internal;

import static java.util.logging.Level.FINE;

import com.linecorp.armeria.common.RequestContext;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.logging.Logger;
import javax.annotation.Nullable;

final class RequestContextAccess {
  private static final Logger logger = Logger.getLogger(RequestContextAccess.class.getName());

  @Nullable private static final MethodHandle REMOTE_ADDRESS = findAccessorOrNull("remoteAddress");
  @Nullable private static final MethodHandle LOCAL_ADDRESS = findAccessorOrNull("localAddress");

  @Nullable
  public static SocketAddress remoteAddress(RequestContext requestContext) {
    return getAddress(REMOTE_ADDRESS, requestContext);
  }

  @Nullable
  public static SocketAddress localAddress(RequestContext requestContext) {
    return getAddress(LOCAL_ADDRESS, requestContext);
  }

  @Nullable
  private static SocketAddress getAddress(
      @Nullable MethodHandle methodHandle, RequestContext requestContext) {
    if (methodHandle != null) {
      try {
        return (SocketAddress) methodHandle.invoke(requestContext);
      } catch (Throwable t) {
        logger.log(FINE, "Failed to get Armeria request address", t);
      }
    }
    return null;
  }

  @Nullable
  private static MethodHandle findAccessorOrNull(String methodName) {
    try {
      MethodHandles.Lookup lookup = MethodHandles.publicLookup();
      try {
        return lookup.findVirtual(
            RequestContext.class, methodName, MethodType.methodType(SocketAddress.class));
      } catch (NoSuchMethodException ignored) {
        // The return type changed from SocketAddress to InetSocketAddress in 1.24.0.
        return lookup.findVirtual(
            RequestContext.class, methodName, MethodType.methodType(InetSocketAddress.class));
      }
    } catch (Throwable t) {
      logger.log(FINE, "Failed to resolve Armeria RequestContext." + methodName, t);
      return null;
    }
  }

  private RequestContextAccess() {}
}
