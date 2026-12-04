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
  private static final String CONTENT_LENGTH = "Content-Length";
  private static final String INCLUDE_PREFIX = "org.eclipse.jetty.server.include.";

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

  private static final ClassValue<JettyIncludeAccess> JETTY_INCLUDE_ACCESS =
      new ClassValue<JettyIncludeAccess>() {
        @Override
        protected JettyIncludeAccess computeValue(Class<?> type) {
          try {
            return new JettyIncludeAccess(
                MethodHandles.publicLookup()
                    .findVirtual(type, "isIncluding", MethodType.methodType(boolean.class)),
                false);
          } catch (NoSuchMethodException e) {
            // Jetty 8 keeps the include state on the connection rather than the response.
            if (JETTY_RESPONSE.equals(type.getName())) {
              return new JettyIncludeAccess(findLegacyJettyIsIncluding(type).orElse(null), true);
            }
            logger.log(FINE, "Failed to access Jetty include state", e);
          } catch (IllegalAccessException e) {
            logger.log(FINE, "Failed to access Jetty include state", e);
          }
          return new JettyIncludeAccess(null, false);
        }
      };

  public static boolean isJettyResponse(Object response) {
    String name = response.getClass().getName();
    return JETTY_RESPONSE.equals(name)
        || JETTY_EE9_RESPONSE.equals(name)
        || JETTY_EE10_RESPONSE.equals(name);
  }

  public static boolean isSupportedResponse(Object response) {
    return isJettyResponse(response) || isTomcatFacade(response);
  }

  public static boolean isTomcatFacade(Object response) {
    return TOMCAT_FACADE.equals(response.getClass().getName());
  }

  public static boolean isTomcatIncludeResponse(Object response) {
    return "org.apache.catalina.core.ApplicationHttpResponse".equals(response.getClass().getName());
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
    if (!state.hasEffectiveLengthReader()) {
      state.setEffectiveLengthReader(() -> getTomcatLength(coyoteResponse));
    }
  }

  public static void setTomcatLength(
      long length, IntConsumer setLength, BiConsumer<String, String> setHeader) {
    if (length <= Integer.MAX_VALUE) {
      setLength.accept((int) length);
    } else {
      setHeader.accept(CONTENT_LENGTH, Long.toString(length));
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
    boolean prefixed =
        nameOrLength instanceof String && ((String) nameOrLength).startsWith(INCLUDE_PREFIX);
    long declared =
        declaredLength(
            prefixed ? ((String) nameOrLength).substring(INCLUDE_PREFIX.length()) : nameOrLength,
            value);
    if (declared != UNKNOWN_LENGTH && jettyAcceptsLength(response, method, prefixed)) {
      state.applicationSetLength(declared);
    }
  }

  public static void setJettyLength(
      Object response, long length, IntConsumer setLength, BiConsumer<String, String> setHeader) {
    setJettyLength(response, length, setLength, setHeader, false);
  }

  public static void setJettyLength(
      Object response,
      long length,
      IntConsumer setLength,
      BiConsumer<String, String> setHeader,
      boolean includeWrapper) {
    if (includeWrapper || jettyAcceptsLength(response, "setHeader", true)) {
      setHeader.accept(INCLUDE_PREFIX + CONTENT_LENGTH, Long.toString(length));
    } else if (length <= Integer.MAX_VALUE) {
      setLength.accept((int) length);
    } else {
      setHeader.accept(CONTENT_LENGTH, Long.toString(length));
    }
  }

  private static long declaredLength(Object nameOrLength, @Nullable Object value) {
    if (nameOrLength instanceof Number) {
      return ((Number) nameOrLength).longValue();
    }
    if (nameOrLength instanceof String
        && (CONTENT_LENGTH.equalsIgnoreCase((String) nameOrLength)
            || (INCLUDE_PREFIX + CONTENT_LENGTH).equals(nameOrLength))) {
      return value instanceof Number ? ((Number) value).longValue() : parseLength((String) value);
    }
    return UNKNOWN_LENGTH;
  }

  private static boolean jettyAcceptsLength(Object response, String method, boolean prefixed) {
    if (JETTY_EE10_RESPONSE.equals(response.getClass().getName())) {
      return !prefixed;
    }
    JettyIncludeAccess access = JETTY_INCLUDE_ACCESS.get(response.getClass());
    if (access.isIncluding == null) {
      return false;
    }
    try {
      return (boolean) access.isIncluding.invoke(response)
          ? prefixed
              && ("setHeader".equals(method) || (access.jetty8 && "addHeader".equals(method)))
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

  private static final class JettyIncludeAccess {
    @Nullable private final MethodHandle isIncluding;
    private final boolean jetty8;

    private JettyIncludeAccess(@Nullable MethodHandle isIncluding, boolean jetty8) {
      this.isIncluding = isIncluding;
      this.jetty8 = jetty8;
    }
  }

  private SnippetResponseBody() {}
}
