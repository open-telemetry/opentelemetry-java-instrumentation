/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.common.response;

import static io.opentelemetry.javaagent.bootstrap.servlet.ResponseBodyState.UNKNOWN_LENGTH;
import static io.opentelemetry.javaagent.instrumentation.servlet.common.response.SnippetResponseBodyInstrumentation.JETTY_EE10_RESPONSE;
import static io.opentelemetry.javaagent.instrumentation.servlet.common.response.SnippetResponseBodyInstrumentation.JETTY_EE9_RESPONSE;
import static io.opentelemetry.javaagent.instrumentation.servlet.common.response.SnippetResponseBodyInstrumentation.JETTY_RESPONSE;
import static java.util.logging.Level.FINE;

import io.opentelemetry.javaagent.bootstrap.servlet.ResponseBodyState;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.IntConsumer;
import java.util.logging.Logger;
import javax.annotation.Nullable;

public final class SnippetResponseBody {
  private static final Logger logger = Logger.getLogger(SnippetResponseBody.class.getName());
  private static final String TOMCAT_FACADE = "org.apache.catalina.connector.ResponseFacade";
  private static final String INCLUDE_PREFIX = "org.eclipse.jetty.server.include.";
  private static final String INCLUDE_LENGTH = INCLUDE_PREFIX + "Content-Length";

  private static final ClassValue<Optional<MethodHandle>> COYOTE_LENGTH_READER =
      new ClassValue<Optional<MethodHandle>>() {
        @Override
        protected Optional<MethodHandle> computeValue(Class<?> type) {
          while (type != null && !type.getName().equals("org.apache.coyote.Response")) {
            type = type.getSuperclass();
          }
          return type == null
              ? Optional.empty()
              : findMethod(type, "getContentLengthLong", long.class);
        }
      };

  private static final ClassValue<Optional<MethodHandle>> JETTY_IS_INCLUDING =
      new ClassValue<Optional<MethodHandle>>() {
        @Override
        protected Optional<MethodHandle> computeValue(Class<?> type) {
          try {
            return Optional.of(
                MethodHandles.publicLookup()
                    .findVirtual(type, "isIncluding", MethodType.methodType(boolean.class)));
          } catch (NoSuchMethodException e) {
            // Jetty 8 keeps the include state on the connection rather than the response.
            if (JETTY_RESPONSE.equals(type.getName())) {
              return findLegacyJettyIsIncluding(type);
            }
            logger.log(FINE, "Failed to access Jetty include state", e);
          } catch (IllegalAccessException e) {
            logger.log(FINE, "Failed to access Jetty include state", e);
          }
          return Optional.empty();
        }
      };

  private static final ClassValue<Boolean> JETTY_INCLUDE_ADD_LENGTH =
      new ClassValue<Boolean>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
          if (!JETTY_RESPONSE.equals(type.getName())) {
            return false;
          }
          if (findLegacyJettyIsIncluding(type).isPresent()) {
            return true;
          }
          try {
            // Jetty 9.0.4 changed addHeader to delegate to the include-restricted setHeader.
            Class<?> server =
                Class.forName("org.eclipse.jetty.server.Server", false, type.getClassLoader());
            MethodHandle getVersion =
                MethodHandles.publicLookup()
                    .findStatic(server, "getVersion", MethodType.methodType(String.class));
            String version = (String) getVersion.invoke();
            return version.startsWith("9.0.")
                && version.length() >= 5
                && version.charAt(4) >= '0'
                && version.charAt(4) <= '3'
                && (version.length() == 5 || !Character.isDigit(version.charAt(5)));
          } catch (Throwable t) {
            logger.log(FINE, "Failed to determine Jetty include header behavior", t);
            return false;
          }
        }
      };

  public static boolean isJettyResponse(Object response) {
    String name = response.getClass().getName();
    return JETTY_RESPONSE.equals(name)
        || JETTY_EE9_RESPONSE.equals(name)
        || JETTY_EE10_RESPONSE.equals(name);
  }

  public static boolean isSupportedResponse(Object response) {
    return isJettyResponse(response) || TOMCAT_FACADE.equals(response.getClass().getName());
  }

  public static long parseLength(@Nullable String value) {
    if (value == null) {
      return -1;
    }
    try {
      return Long.parseLong(value);
    } catch (NumberFormatException e) {
      return UNKNOWN_LENGTH;
    }
  }

  public static void recordTomcatLength(
      ResponseBodyState state, Object coyoteResponse, Object nameOrLength, @Nullable Object value) {
    long declared = declaredLength(nameOrLength, value);
    if (declared != UNKNOWN_LENGTH) {
      bindTomcatLengthReader(state, coyoteResponse);
      state.applicationSetLength(declared);
    }
  }

  public static void bindTomcatLengthReader(ResponseBodyState state, Object coyoteResponse) {
    if (state.getEffectiveLength() == UNKNOWN_LENGTH) {
      state.setEffectiveLengthReader(() -> getTomcatLength(coyoteResponse));
    }
  }

  public static void recordJettyLength(
      ResponseBodyState state,
      Object response,
      String method,
      Object nameOrLength,
      @Nullable Object value) {
    if (!state.hasOwnedLength()) {
      return;
    }
    long declared = declaredLength(nameOrLength, value);
    boolean prefixed = isPrefixedLength(nameOrLength);
    if (declared != UNKNOWN_LENGTH && jettyAcceptsLength(response, method, prefixed)) {
      state.applicationSetLength(declared);
    }
  }

  public static void restoreJettyLength(
      ResponseBodyState state,
      Object response,
      long length,
      IntConsumer setLength,
      BiConsumer<String, String> setHeader) {
    setLength.accept((int) length);
    if (state.getEffectiveLength() != length && jettyAcceptsLength(response, "setHeader", true)) {
      // Older Jetty versions only accept this header spelling during an include.
      setHeader.accept(INCLUDE_LENGTH, Long.toString(length));
    }
  }

  private static long declaredLength(Object nameOrLength, @Nullable Object value) {
    if (nameOrLength instanceof Number) {
      return ((Number) nameOrLength).longValue();
    }
    String headerName;
    if (nameOrLength instanceof String) {
      headerName = (String) nameOrLength;
    } else if (nameOrLength != null
        && "org.eclipse.jetty.http.HttpHeader".equals(nameOrLength.getClass().getName())) {
      headerName = nameOrLength.toString();
    } else {
      headerName = null;
    }
    if (headerName != null
        && ("Content-Length".equalsIgnoreCase(headerName) || isPrefixedLength(headerName))) {
      return value instanceof Number ? ((Number) value).longValue() : parseLength((String) value);
    }
    return UNKNOWN_LENGTH;
  }

  private static boolean isPrefixedLength(Object name) {
    if (!(name instanceof String)) {
      return false;
    }
    String header = (String) name;
    return header.startsWith(INCLUDE_PREFIX)
        && "Content-Length".equalsIgnoreCase(header.substring(INCLUDE_PREFIX.length()));
  }

  private static boolean jettyAcceptsLength(Object response, String method, boolean prefixed) {
    if (JETTY_EE10_RESPONSE.equals(response.getClass().getName())) {
      return !prefixed;
    }
    Optional<MethodHandle> isIncluding = JETTY_IS_INCLUDING.get(response.getClass());
    if (!isIncluding.isPresent()) {
      return false;
    }
    try {
      return (boolean) isIncluding.get().invoke(response)
          ? prefixed
              && ("setHeader".equals(method)
                  || ("addHeader".equals(method)
                      && JETTY_INCLUDE_ADD_LENGTH.get(response.getClass())))
          : !prefixed;
    } catch (Throwable t) {
      logger.log(FINE, "Failed to check whether Jetty is including", t);
      return false;
    }
  }

  private static long getTomcatLength(Object response) {
    Optional<MethodHandle> reader = COYOTE_LENGTH_READER.get(response.getClass());
    if (reader.isPresent()) {
      try {
        return (long) reader.get().invoke(response);
      } catch (Throwable t) {
        logger.log(FINE, "Failed to read Tomcat's effective Content-Length", t);
      }
    }
    return UNKNOWN_LENGTH;
  }

  private static Optional<MethodHandle> findLegacyJettyIsIncluding(Class<?> type) {
    try {
      Field connection = type.getDeclaredField("_connection");
      Optional<MethodHandle> isIncluding =
          findMethod(connection.getType(), "isIncluding", boolean.class);
      if (isIncluding.isPresent()) {
        connection.setAccessible(true);
        return Optional.of(
            MethodHandles.filterArguments(
                isIncluding.get(), 0, MethodHandles.lookup().unreflectGetter(connection)));
      }
    } catch (NoSuchFieldException | IllegalAccessException e) {
      logger.log(FINE, "Failed to access the legacy Jetty connection", e);
    }
    return Optional.empty();
  }

  private static Optional<MethodHandle> findMethod(
      Class<?> type, String name, Class<?> returnType) {
    try {
      return Optional.of(
          MethodHandles.publicLookup().findVirtual(type, name, MethodType.methodType(returnType)));
    } catch (NoSuchMethodException | IllegalAccessException e) {
      logger.log(FINE, "Failed to access " + name, e);
      return Optional.empty();
    }
  }

  private SnippetResponseBody() {}
}
