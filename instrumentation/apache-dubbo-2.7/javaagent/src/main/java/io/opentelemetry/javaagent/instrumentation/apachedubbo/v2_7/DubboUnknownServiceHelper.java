/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.apachedubbo.v2_7;

import static io.opentelemetry.javaagent.instrumentation.apachedubbo.v2_7.DubboSingletons.serverInstrumenter;
import static java.lang.invoke.MethodType.methodType;
import static java.util.Collections.emptyList;
import static java.util.logging.Level.FINE;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.instrumentation.apachedubbo.v2_7.DubboRequest;
import io.opentelemetry.instrumentation.apachedubbo.v2_7.internal.DubboInternalHelper;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.InstrumenterUtil;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import org.apache.dubbo.remoting.Channel;
import org.apache.dubbo.remoting.RemotingException;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcInvocation;

public class DubboUnknownServiceHelper {

  private static final Logger logger = Logger.getLogger(DubboUnknownServiceHelper.class.getName());

  private static final TextMapGetter<Map<String, String>> mapGetter =
      new TextMapGetter<Map<String, String>>() {
        @Override
        public Iterable<String> keys(Map<String, String> carrier) {
          return carrier.keySet();
        }

        @Override
        @Nullable
        public String get(@Nullable Map<String, String> carrier, String key) {
          return carrier != null ? carrier.get(key) : null;
        }
      };

  private static final TextMapGetter<Object> httpRequestGetter =
      new TextMapGetter<Object>() {
        @Override
        @SuppressWarnings("unchecked") // headerNames() returns Collection<String> at runtime
        public Iterable<String> keys(Object carrier) {
          HttpRequestAccess access = HttpRequestAccess.resolve(carrier);
          if (access == null) {
            return emptyList();
          }
          try {
            return (Collection<String>) access.headerNames.invoke(carrier);
          } catch (Throwable t) {
            logger.log(FINE, "Failed to get Dubbo request header names", t);
            return emptyList();
          }
        }

        @Override
        @Nullable
        public String get(@Nullable Object carrier, String key) {
          if (carrier == null) {
            return null;
          }
          HttpRequestAccess access = HttpRequestAccess.resolve(carrier);
          if (access == null) {
            return null;
          }
          try {
            return (String) access.header.invoke(carrier, (CharSequence) key);
          } catch (Throwable t) {
            logger.log(FINE, "Failed to get Dubbo request header", t);
            return null;
          }
        }
      };

  private static final VirtualField<RpcInvocation, Boolean> UNKNOWN_SERVICE_SPAN_RECORDED =
      VirtualField.find(RpcInvocation.class, Boolean.class);

  @Nullable private static final Method statusCodeMethod = findStatusCodeMethod();

  /**
   * Creates an unknown service span when {@code DubboProtocol.getInvoker()} throws because the
   * requested service is not registered in the exporter map. This handles the Dubbo protocol
   * (binary) case where decode succeeds past {@code PermittedSerializationKeeper} (older Dubbo
   * versions without the check, or generic invocations that pass) but the invoker lookup fails.
   * Trace context is extracted from invocation attachments, falling back to the current context
   * when no parent is propagated.
   *
   * <p>Only {@code RemotingException} with "Not found exported service" triggers span creation;
   * other getInvoker failures are not unknown-service errors and are ignored.
   */
  @SuppressWarnings("deprecation") // Dubbo 2.7 API: getAttachments()
  public static void createUnknownServiceSpan(
      RpcInvocation rpcInvocation,
      @Nullable InetSocketAddress remoteAddress,
      Throwable throwable,
      Instant startTime,
      Instant endTime) {

    if (!isUnknownServiceInvokerFailure(throwable) || isAlreadyRecorded(rpcInvocation)) {
      return;
    }

    DubboRequest request =
        DubboInternalHelper.createForUnknownService(
            rpcInvocation, buildOriginalFullMethodName(rpcInvocation), remoteAddress);

    Context parentContext =
        GlobalOpenTelemetry.getPropagators()
            .getTextMapPropagator()
            .extract(Context.current(), rpcInvocation.getAttachments(), mapGetter);

    startAndEndSpan(serverInstrumenter(), parentContext, request, throwable, startTime, endTime);
  }

  /**
   * Creates an unknown service span when {@code DecodeableRpcInvocation.decode()} throws because
   * {@code PermittedSerializationKeeper} rejects the request for an unregistered service. This
   * happens in newer Dubbo versions that enforce serialization security checks.
   *
   * <p>Only {@code IOException} whose message contains "invocation rejected" (the signature of
   * {@code PermittedSerializationKeeper}) triggers span creation. Other decode failures (malformed
   * streams, unsupported serialization, argument deserialization for registered services, etc.) are
   * not unknown-service errors and are ignored.
   *
   * <p>Note: trace context is unavailable in this path because in the Dubbo protocol wire format,
   * attachments (which carry traceparent) are serialized after parameter values and haven't been
   * read when the decode fails. The resulting span uses the current context as its parent, or is a
   * root span when there is no current span.
   */
  public static void createUnknownServiceSpanFromDecode(
      RpcInvocation rpcInvocation,
      Object channelObj,
      Throwable throwable,
      Instant startTime,
      Instant endTime) {

    if (!isUnknownServiceDecodeFailure(throwable) || isAlreadyRecorded(rpcInvocation)) {
      return;
    }

    InetSocketAddress remoteAddress = null;
    try {
      Channel channel = (Channel) channelObj;
      remoteAddress = channel.getRemoteAddress();
    } catch (Throwable ignored) {
      // channel type may not match in some versions
    }

    DubboRequest request =
        DubboInternalHelper.createForUnknownService(
            rpcInvocation, buildOriginalFullMethodName(rpcInvocation), remoteAddress);

    startAndEndSpan(
        serverInstrumenter(), Context.current(), request, throwable, startTime, endTime);
  }

  /**
   * Creates an unknown service span for the Dubbo Triple protocol (gRPC over HTTP/2). Unlike the
   * Dubbo protocol (binary), Triple transmits trace context as HTTP/2 headers, so the parent
   * context can be extracted even when service routing fails, falling back to the current context
   * when no parent is propagated.
   *
   * <p>Only {@code HttpStatusException} with status 404 (the Dubbo Triple not-found outcome)
   * triggers span creation. Other Triple failures (e.g., descriptor/codec construction for
   * recognized methods) are not unknown-service errors and are ignored.
   *
   * <p>Uses cached MethodHandles to access the HttpRequest object because Triple classes (from
   * dubbo-rpc-triple / dubbo-remoting-http12) are not available at compile time against Dubbo 2.7.
   *
   * @param requestObj the HttpRequest object from GrpcRequestHandlerMapping.getRequestHandler()
   * @param throwable the exception thrown (HttpStatusException with 404 for not-found)
   * @param startTime timestamp when the method was entered
   * @param endTime timestamp when the method exited
   */
  public static void createUnknownServiceSpanFromTriple(
      Object requestObj, Throwable throwable, Instant startTime, Instant endTime) {

    if (!isTripleNotFoundFailure(throwable)) {
      return;
    }

    HttpRequestAccess access = HttpRequestAccess.resolve(requestObj);
    if (access == null) {
      return;
    }

    String uri;
    try {
      uri = (String) access.uri.invoke(requestObj);
    } catch (Throwable t) {
      logger.log(FINE, "Failed to get Dubbo request URI", t);
      return;
    }
    if (uri == null) {
      return;
    }

    String fullMethodName = parseFullMethodName(uri);

    RpcInvocation rpcInvocation = new RpcInvocation();

    InetSocketAddress remoteAddress = buildRemoteSocketAddress(access, requestObj);

    DubboRequest request =
        DubboInternalHelper.createForUnknownService(rpcInvocation, fullMethodName, remoteAddress);

    Context parentContext =
        GlobalOpenTelemetry.getPropagators()
            .getTextMapPropagator()
            .extract(Context.current(), requestObj, httpRequestGetter);

    startAndEndSpan(serverInstrumenter(), parentContext, request, throwable, startTime, endTime);
  }

  /**
   * Returns {@code true} if the throwable indicates that {@code PermittedSerializationKeeper}
   * rejected the request because the service is not registered.
   */
  static boolean isUnknownServiceDecodeFailure(Throwable throwable) {
    if (!(throwable instanceof IOException)) {
      return false;
    }
    String message = throwable.getMessage();
    return message != null && message.contains("invocation rejected");
  }

  /**
   * Returns {@code true} if the throwable indicates that {@code DubboProtocol.getInvoker()} could
   * not find the requested service in the exporter map.
   */
  static boolean isUnknownServiceInvokerFailure(Throwable throwable) {
    if (!(throwable instanceof RemotingException)) {
      return false;
    }
    String message = throwable.getMessage();
    return message != null && message.contains("Not found exported service");
  }

  /** Returns {@code true} if the throwable is a Dubbo Triple 404 (service not found). */
  static boolean isTripleNotFoundFailure(Throwable throwable) {
    if (statusCodeMethod == null || throwable.getClass() != statusCodeMethod.getDeclaringClass()) {
      return false;
    }
    try {
      Object status = statusCodeMethod.invoke(throwable);
      return status instanceof Integer && (Integer) status == 404;
    } catch (ReflectiveOperationException e) {
      logger.log(FINE, "Failed to get Dubbo response status code", e);
      return false;
    }
  }

  @Nullable
  private static Method findStatusCodeMethod() {
    try {
      Class<?> exceptionClass =
          Class.forName(
              "org.apache.dubbo.remoting.http12.exception.HttpStatusException",
              false,
              DubboUnknownServiceHelper.class.getClassLoader());
      return exceptionClass.getMethod("getStatusCode");
    } catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {
      return null;
    }
  }

  /**
   * Parses a Triple/gRPC URI path into a full method name. Input format: {@code
   * /ServiceName/MethodName} Output format: {@code ServiceName/MethodName}
   */
  private static String parseFullMethodName(String uri) {
    if (uri.startsWith("/")) {
      return uri.substring(1);
    }
    return uri;
  }

  @Nullable
  private static InetSocketAddress buildRemoteSocketAddress(
      HttpRequestAccess access, Object requestObj) {
    try {
      String addr = (String) access.remoteAddr.invoke(requestObj);
      int port = (int) access.remotePort.invoke(requestObj);
      if (addr != null && port > 0) {
        return new InetSocketAddress(addr, port);
      }
    } catch (Throwable t) {
      logger.log(FINE, "Failed to get Dubbo remote address", t);
    }
    return null;
  }

  private static boolean isAlreadyRecorded(RpcInvocation rpcInvocation) {
    if (Boolean.TRUE.equals(UNKNOWN_SERVICE_SPAN_RECORDED.get(rpcInvocation))) {
      return true;
    }
    UNKNOWN_SERVICE_SPAN_RECORDED.set(rpcInvocation, true);
    return false;
  }

  @SuppressWarnings("deprecation") // Dubbo 2.7 API
  private static String buildOriginalFullMethodName(RpcInvocation rpcInvocation) {
    String path = rpcInvocation.getAttachment("path");
    String method = rpcInvocation.getMethodName();
    return (path != null ? path : "unknown") + "/" + (method != null ? method : "unknown");
  }

  private static void startAndEndSpan(
      Instrumenter<DubboRequest, Result> instrumenter,
      Context parentContext,
      DubboRequest request,
      Throwable throwable,
      Instant startTime,
      Instant endTime) {
    if (instrumenter.shouldStart(parentContext, request)) {
      InstrumenterUtil.startAndEnd(
          instrumenter, parentContext, request, null, throwable, startTime, endTime);
    }
  }

  private DubboUnknownServiceHelper() {}

  /**
   * Lazily-cached MethodHandles for Dubbo Triple protocol's HttpRequest interface. Resolved once
   * from the runtime class to avoid per-call reflection overhead. The HttpRequest class (from
   * dubbo-remoting-http12) is not available at compile time against Dubbo 2.7.
   */
  private static class HttpRequestAccess {
    private static final Object UNAVAILABLE = new Object();
    private static volatile Object instance;

    final MethodHandle uri;
    final MethodHandle header;
    final MethodHandle headerNames;
    final MethodHandle remoteAddr;
    final MethodHandle remotePort;

    private HttpRequestAccess(Class<?> clazz) throws ReflectiveOperationException {
      MethodHandles.Lookup lookup = MethodHandles.publicLookup();
      uri = lookup.findVirtual(clazz, "uri", methodType(String.class));
      header = lookup.findVirtual(clazz, "header", methodType(String.class, CharSequence.class));
      headerNames = lookup.findVirtual(clazz, "headerNames", methodType(Collection.class));
      remoteAddr = lookup.findVirtual(clazz, "remoteAddr", methodType(String.class));
      remotePort = lookup.findVirtual(clazz, "remotePort", methodType(int.class));
    }

    @Nullable
    static HttpRequestAccess resolve(Object requestObj) {
      Object ref = instance;
      if (ref == null) {
        try {
          ref = new HttpRequestAccess(requestObj.getClass());
        } catch (Throwable ignored) {
          ref = UNAVAILABLE;
        }
        instance = ref;
      }
      return ref instanceof HttpRequestAccess ? (HttpRequestAccess) ref : null;
    }
  }
}
