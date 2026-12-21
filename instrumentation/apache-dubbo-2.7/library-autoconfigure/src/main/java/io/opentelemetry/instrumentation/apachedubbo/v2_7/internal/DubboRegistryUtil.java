/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7.internal;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import javax.annotation.Nullable;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.RpcInvocation;
import org.apache.dubbo.rpc.cluster.Directory;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class DubboRegistryUtil {

  private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

  private static final ClassValue<MethodHandle> directoryAccessorCache =
      createAccessor("getDirectory", "directory");
  private static final ClassValue<MethodHandle> registryAccessorCache =
      createAccessor("getRegistry", "registry");
  private static final ClassValue<MethodHandle> urlAccessorCache = createAccessor("getUrl", null);

  @Nullable private static final MethodHandle invocationAttributes = findInvocationAttributes();

  private static final ScopedThreadValue<CapturedRegistry> currentRegistry =
      new ScopedThreadValue<>();

  /** Returns the previous capture so the cluster invoker can restore it on exit. */
  @Nullable
  static CapturedRegistry captureRegistryAddress(Invocation invocation, String address) {
    return currentRegistry.set(new CapturedRegistry(invocationKey(invocation), address));
  }

  static void restoreCapturedRegistry(@Nullable CapturedRegistry previous) {
    currentRegistry.restore(previous);
  }

  @Nullable
  public static String extractRegistryAddress(RpcInvocation invocation) {
    CapturedRegistry captured = currentRegistry.get();
    if (captured != null && captured.invocationKey == invocationKey(invocation)) {
      return captured.address;
    }

    Invoker<?> invoker = invocation.getInvoker();
    if (invoker == null) {
      return null;
    }

    Directory<?> directory = getDirectory(invoker);
    if (directory != null) {
      String address = tryExtractRegistryAddressFromDirectory(directory);
      if (address != null) {
        return address;
      }
    }

    return null;
  }

  private static Object invocationKey(Invocation invocation) {
    if (invocationAttributes != null) {
      try {
        // Dubbo shares this map with copies of the invocation (e.g., in MergeableClusterInvoker).
        Map<?, ?> attributes = (Map<?, ?>) invocationAttributes.invokeExact(invocation);
        if (attributes != null) {
          return attributes;
        }
      } catch (Throwable ignored) {
        // Fall back to invocation identity if the accessor is unavailable on this implementation.
      }
    }
    return invocation;
  }

  @Nullable
  private static MethodHandle findInvocationAttributes() {
    try {
      return LOOKUP.findVirtual(
          Invocation.class, "getAttributes", MethodType.methodType(Map.class));
    } catch (NoSuchMethodException | IllegalAccessException ignored) {
      // Older Dubbo 2.7 versions have no local invocation attributes.
      return null;
    }
  }

  public static String buildServiceTarget(URL url) {
    String interfaceName = url.getServiceInterface();
    if (interfaceName == null || interfaceName.isEmpty()) {
      interfaceName = url.getPath();
    }
    if (interfaceName == null || interfaceName.isEmpty()) {
      return "";
    }

    String version = url.getParameter("version");
    String group = url.getParameter("group");
    boolean hasVersion = version != null && !version.isEmpty();
    boolean hasGroup = group != null && !group.isEmpty();

    if (!hasVersion && !hasGroup) {
      return interfaceName;
    }

    StringBuilder sb = new StringBuilder(interfaceName);
    sb.append(':');
    if (hasVersion) {
      sb.append(version);
    }
    if (hasGroup) {
      sb.append(':').append(group);
    }
    return sb.toString();
  }

  @Nullable
  private static Directory<?> getDirectory(Invoker<?> invoker) {
    MethodHandle mh = directoryAccessorCache.get(invoker.getClass());
    if (mh == null) {
      return null;
    }
    try {
      Object obj = mh.invoke(invoker);
      return obj instanceof Directory ? (Directory<?>) obj : null;
    } catch (Throwable ignored) {
      return null;
    }
  }

  /**
   * Resolves {@code protocol://host:port} from a registry-backed directory (for example {@code
   * RegistryDirectory}), using {@code getRegistry()} when present and otherwise the {@code
   * registry} field. Called once per consumer refer when {@link RegistryCapturingClusterWrapper}
   * wraps the cluster invoker.
   */
  @Nullable
  static String tryExtractRegistryAddressFromDirectory(Directory<?> directory) {
    MethodHandle getRegistry = registryAccessorCache.get(directory.getClass());
    if (getRegistry == null) {
      return null;
    }
    try {
      Object registry = getRegistry.invoke(directory);
      if (registry == null) {
        return null;
      }
      MethodHandle getUrl = urlAccessorCache.get(registry.getClass());
      if (getUrl == null) {
        return null;
      }
      Object urlObj = getUrl.invoke(registry);
      if (!(urlObj instanceof URL)) {
        return null;
      }
      URL url = (URL) urlObj;
      return url.getProtocol() + "://" + url.getAddress();
    } catch (Throwable ignored) {
      return null;
    }
  }

  private static ClassValue<MethodHandle> createAccessor(
      String methodName, @Nullable String fieldName) {
    return new ClassValue<MethodHandle>() {
      @Nullable
      @Override
      protected MethodHandle computeValue(Class<?> type) {
        MethodHandle mh = resolveMethod(type, methodName);
        if (mh != null) {
          return mh;
        }
        if (fieldName != null) {
          mh = resolveField(type, fieldName);
          if (mh != null) {
            return mh;
          }
        }
        return null;
      }
    };
  }

  @Nullable
  private static MethodHandle resolveMethod(Class<?> clazz, String name) {
    try {
      Method m = clazz.getMethod(name);
      return LOOKUP.unreflect(m);
    } catch (NoSuchMethodException | IllegalAccessException ignored) {
      // ignore
    }
    return null;
  }

  @Nullable
  private static MethodHandle resolveField(Class<?> clazz, String name) {
    for (Class<?> c = clazz; c != null && c != Object.class; c = c.getSuperclass()) {
      try {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return LOOKUP.unreflectGetter(f);
      } catch (NoSuchFieldException | IllegalAccessException ignored) {
        // ignore
      }
    }
    return null;
  }

  private DubboRegistryUtil() {}

  static final class CapturedRegistry {
    private final Object invocationKey;
    private final String address;

    private CapturedRegistry(Object invocationKey, String address) {
      this.invocationKey = invocationKey;
      this.address = address;
    }
  }
}
