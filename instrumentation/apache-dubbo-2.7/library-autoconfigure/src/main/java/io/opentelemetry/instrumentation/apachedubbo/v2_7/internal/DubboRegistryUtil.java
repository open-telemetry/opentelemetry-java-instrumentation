/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7.internal;

import static java.lang.invoke.MethodType.methodType;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import javax.annotation.Nullable;
import org.apache.dubbo.common.URL;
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
  private static final ClassValue<MethodHandle> urlAccessorCache =
      new ClassValue<MethodHandle>() {
        @Nullable
        @Override
        protected MethodHandle computeValue(Class<?> type) {
          try {
            return LOOKUP.findVirtual(type, "getUrl", methodType(URL.class));
          } catch (NoSuchMethodException | IllegalAccessException ignored) {
            return null;
          }
        }
      };

  private static final ThreadLocal<String> currentRegistryAddress = new ThreadLocal<>();

  /**
   * Used by {@link RegistryCapturingInvoker} while the cluster delegate runs (including into
   * consumer protocol filters). Returns the previous value so callers can restore it.
   */
  @Nullable
  static String pushCapturedRegistryAddress(String address) {
    String previous = currentRegistryAddress.get();
    currentRegistryAddress.set(address);
    return previous;
  }

  static void restoreCapturedRegistryAddress(@Nullable String previous) {
    if (previous == null) {
      currentRegistryAddress.remove();
    } else {
      currentRegistryAddress.set(previous);
    }
  }

  @Nullable
  public static String extractRegistryAddress(RpcInvocation invocation) {
    String captured = currentRegistryAddress.get();
    if (captured != null) {
      return captured;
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
}
