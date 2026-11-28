/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.boot.resources;

import static java.util.logging.Level.FINER;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Optional;
import java.util.logging.Logger;
import javax.annotation.Nullable;

class SystemHelper {
  private static final Logger logger = Logger.getLogger(SystemHelper.class.getName());

  private final ClassLoader classLoader;
  private final boolean addBootInfPrefix;

  SystemHelper() {
    ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
    classLoader =
        contextClassLoader != null ? contextClassLoader : ClassLoader.getSystemClassLoader();
    addBootInfPrefix = classLoader.getResource("BOOT-INF/classes/") != null;
    if (addBootInfPrefix) {
      logger.log(FINER, "Detected presence of BOOT-INF/classes/");
    }
  }

  @Nullable
  String getenv(String name) {
    return System.getenv(name);
  }

  @Nullable
  String getProperty(String key) {
    return System.getProperty(key);
  }

  /**
   * Opens a classpath resource that lives alongside the application's classes. In Spring Boot
   * bootJar layouts the application classes live under {@code BOOT-INF/classes/}, so the prefix is
   * applied when that layout is detected.
   */
  @Nullable
  InputStream openClasspathResource(String filename) {
    String path = addBootInfPrefix ? "BOOT-INF/classes/" + filename : filename;
    return classLoader.getResourceAsStream(path);
  }

  /**
   * Opens a classpath resource that always lives at the jar root, regardless of bootJar layout.
   * This is used for things like {@code META-INF/build-info.properties}, which Spring Boot places
   * at the jar root rather than under {@code BOOT-INF/classes/}.
   */
  @Nullable
  InputStream openJarRootResource(String path) {
    return classLoader.getResourceAsStream(path);
  }

  InputStream openFile(String filename) throws IOException {
    return Files.newInputStream(Paths.get(filename));
  }

  /**
   * Attempts to use ProcessHandle to get the full commandline of the current process (including the
   * main method arguments). Will only succeed on java 9+.
   */
  @SuppressWarnings("unchecked")
  String[] attemptGetCommandLineArgsViaReflection() throws ReflectiveOperationException {
    if (ProcessHandleAccess.processHandleClass == null || ProcessHandleAccess.infoClass == null) {
      throw new ClassNotFoundException("java.lang.ProcessHandle");
    }
    if (ProcessHandleAccess.currentMethod == null
        || ProcessHandleAccess.infoMethod == null
        || ProcessHandleAccess.argumentsMethod == null) {
      throw new NoSuchMethodException("ProcessHandle command line accessors are unavailable");
    }
    Object currentInstance = ProcessHandleAccess.currentMethod.invoke(null);
    Object info = ProcessHandleAccess.infoMethod.invoke(currentInstance);
    Optional<String[]> optionalArgs =
        (Optional<String[]>) ProcessHandleAccess.argumentsMethod.invoke(info);
    return optionalArgs.orElse(new String[0]);
  }

  private static final class ProcessHandleAccess {
    @Nullable
    private static final Class<?> processHandleClass = findClass("java.lang.ProcessHandle");

    @Nullable private static final Class<?> infoClass = findClass("java.lang.ProcessHandle$Info");
    @Nullable private static final Method currentMethod = findMethod(processHandleClass, "current");
    @Nullable private static final Method infoMethod = findMethod(processHandleClass, "info");
    @Nullable private static final Method argumentsMethod = findMethod(infoClass, "arguments");

    @Nullable
    private static Class<?> findClass(String name) {
      try {
        return Class.forName(name, false, SystemHelper.class.getClassLoader());
      } catch (ClassNotFoundException ignored) {
        return null;
      }
    }

    @Nullable
    private static Method findMethod(@Nullable Class<?> type, String name) {
      if (type == null) {
        return null;
      }
      try {
        return type.getMethod(name);
      } catch (NoSuchMethodException ignored) {
        return null;
      }
    }
  }
}
