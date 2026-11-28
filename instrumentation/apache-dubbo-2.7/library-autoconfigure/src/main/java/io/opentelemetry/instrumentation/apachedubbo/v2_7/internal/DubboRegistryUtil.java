/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7.internal;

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

  private static final ClassValue<Accessor> DIRECTORY_ACCESSOR =
      createAccessor("getDirectory", "directory");
  private static final ClassValue<Accessor> REGISTRY_ACCESSOR =
      createAccessor("getRegistry", "registry");
  private static final ClassValue<Accessor> URL_ACCESSOR = createAccessor("getUrl", null);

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
    Accessor accessor = DIRECTORY_ACCESSOR.get(invoker.getClass());
    if (accessor == null) {
      return null;
    }
    try {
      Object obj = accessor.get(invoker);
      return obj instanceof Directory ? (Directory<?>) obj : null;
    } catch (Throwable t) {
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
    Accessor getRegistry = REGISTRY_ACCESSOR.get(directory.getClass());
    if (getRegistry == null) {
      return null;
    }
    try {
      Object registry = getRegistry.get(directory);
      if (registry == null) {
        return null;
      }
      Accessor getUrl = URL_ACCESSOR.get(registry.getClass());
      if (getUrl == null) {
        return null;
      }
      Object urlObj = getUrl.get(registry);
      if (!(urlObj instanceof URL)) {
        return null;
      }
      URL url = (URL) urlObj;
      return url.getProtocol() + "://" + url.getAddress();
    } catch (Throwable t) {
      return null;
    }
  }

  private static ClassValue<Accessor> createAccessor(String methodName, @Nullable String fieldName) {
    return new ClassValue<Accessor>() {
      @Nullable
      @Override
      protected Accessor computeValue(Class<?> type) {
        Accessor accessor = resolveMethod(type, methodName);
        if (accessor != null) {
          return accessor;
        }
        if (fieldName != null) {
          accessor = resolveField(type, fieldName);
          if (accessor != null) {
            return accessor;
          }
        }
        return null;
      }
    };
  }

  @Nullable
  private static Accessor resolveMethod(Class<?> clazz, String name) {
    try {
      Method m = clazz.getMethod(name);
      MethodHandle handle = LOOKUP.unreflect(m);
      return target -> handle.invoke(target);
    } catch (NoSuchMethodException | IllegalAccessException ignored) {
      // ignore
    }
    return null;
  }

  @Nullable
  private static Accessor resolveField(Class<?> clazz, String name) {
    for (Class<?> c = clazz; c != null && c != Object.class; c = c.getSuperclass()) {
      try {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f::get;
      } catch (NoSuchFieldException ignored) {
        // ignore
      }
    }
    return null;
  }

  private interface Accessor {
    @Nullable
    Object get(Object target) throws Throwable;
  }

  private DubboRegistryUtil() {}
}
