/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7;

import static java.util.logging.Level.FINE;

import io.opentelemetry.context.propagation.TextMapGetter;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import org.apache.dubbo.rpc.RpcInvocation;

final class DubboHeadersGetter implements TextMapGetter<DubboRequest> {

  private static final Logger logger = Logger.getLogger(DubboHeadersGetter.class.getName());

  private static final MethodHandle GET_OBJECT_ATTACHMENTS;

  static {
    MethodHandles.Lookup lookup = MethodHandles.lookup();
    MethodHandle getObjectAttachments = null;
    try {
      getObjectAttachments =
          lookup.findVirtual(
              RpcInvocation.class, "getObjectAttachments", MethodType.methodType(Map.class));
    } catch (Throwable ignored) {
      // ignore
    }
    GET_OBJECT_ATTACHMENTS = getObjectAttachments;
  }

  @Override
  @SuppressWarnings("unchecked") // casting MethodHandle.invoke result
  public Iterable<String> keys(DubboRequest request) {
    RpcInvocation invocation = request.invocation();
    try {
      // In 2.7.6, 2.7.7, the StringToObjectMap implementation does not correctly retrieve the
      // keySet. Therefore, it's advisable to always call getObjectAttachments when it is available.
      if (GET_OBJECT_ATTACHMENTS != null) {
        return ((Map<String, Object>) GET_OBJECT_ATTACHMENTS.invoke(invocation)).keySet();
      }
    } catch (Throwable t) {
      logger.log(FINE, "Failed to get Dubbo object attachments", t);
    }
    return invocation.getAttachments().keySet();
  }

  @Override
  @SuppressWarnings("deprecation") // deprecation for dubbo 3.2.15
  @Nullable
  public String get(@Nullable DubboRequest request, String key) {
    if (request == null) {
      return null;
    }
    return request.invocation().getAttachment(key);
  }
}
