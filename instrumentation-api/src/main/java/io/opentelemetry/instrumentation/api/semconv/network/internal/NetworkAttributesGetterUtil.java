/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.semconv.network.internal;

import io.opentelemetry.instrumentation.api.internal.cache.Cache;
import io.opentelemetry.instrumentation.api.semconv.network.NetworkAttributesGetter;
import java.net.SocketAddress;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class NetworkAttributesGetterUtil {

  private static final Cache<Class<?>, Boolean> localSocketAddressOverrides = Cache.weak();
  private static final Cache<Class<?>, Boolean> peerSocketAddressOverrides = Cache.weak();

  @Nullable
  @SuppressWarnings("deprecation")
  public static <REQUEST, RESPONSE> SocketAddress getLocalSocketAddress(
      NetworkAttributesGetter<REQUEST, RESPONSE> getter,
      REQUEST request,
      @Nullable RESPONSE response) {
    SocketAddress address = getter.getNetworkLocalSocketAddress(request, response);
    if (address != null
        || localSocketAddressOverrides.computeIfAbsent(
            getter.getClass(), type -> overridesSocketAddress(type, "getNetworkLocalSocketAddress"))) {
      return address;
    }
    // Compatibility for implementations that override only the deprecated getter.
    return getter.getNetworkLocalInetSocketAddress(request, response);
  }

  @Nullable
  @SuppressWarnings("deprecation")
  public static <REQUEST, RESPONSE> SocketAddress getPeerSocketAddress(
      NetworkAttributesGetter<REQUEST, RESPONSE> getter,
      REQUEST request,
      @Nullable RESPONSE response) {
    SocketAddress address = getter.getNetworkPeerSocketAddress(request, response);
    if (address != null
        || peerSocketAddressOverrides.computeIfAbsent(
            getter.getClass(), type -> overridesSocketAddress(type, "getNetworkPeerSocketAddress"))) {
      return address;
    }
    // Compatibility for implementations that override only the deprecated getter.
    return getter.getNetworkPeerInetSocketAddress(request, response);
  }

  private static boolean overridesSocketAddress(Class<?> type, String methodName) {
    try {
      // Inspect the erased signature so inherited and generic implementation overrides also count.
      return type.getMethod(methodName, Object.class, Object.class).getDeclaringClass()
          != NetworkAttributesGetter.class;
    } catch (NoSuchMethodException e) {
      throw new IllegalStateException("Missing NetworkAttributesGetter method: " + methodName, e);
    }
  }

  private NetworkAttributesGetterUtil() {}
}
