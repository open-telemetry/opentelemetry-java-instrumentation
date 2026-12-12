/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.integration.v4_1;

import io.opentelemetry.context.propagation.TextMapSetter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.messaging.support.NativeMessageHeaderAccessor;

// Native headers logic inspired by
// https://github.com/spring-attic/spring-cloud-sleuth/blob/v3.0.3/spring-cloud-sleuth-instrumentation/src/main/java/org/springframework/cloud/sleuth/instrument/messaging/MessageHeaderPropagatorSetter.java
enum MessageHeadersSetter implements TextMapSetter<MessageHeaderAccessor> {
  INSTANCE;

  @Override
  public void set(@Nullable MessageHeaderAccessor carrier, String key, String value) {
    if (carrier == null) {
      return;
    }
    carrier.setHeader(key, value);
    // Trace headers must be native for Spring to include them in outgoing STOMP frames.
    // See https://github.com/spring-cloud/spring-cloud-sleuth/issues/716
    setNativeHeader(carrier, key, value);
  }

  private static void setNativeHeader(MessageHeaderAccessor carrier, String key, String value) {
    Object nativeMap = carrier.getHeader(NativeMessageHeaderAccessor.NATIVE_HEADERS);
    if (nativeMap instanceof Map) {
      @SuppressWarnings("unchecked") // casting to same type as used in NativeMessageHeaderAccessor
      Map<String, List<String>> map = (Map<String, List<String>>) nativeMap;
      // mutable, as NativeMessageHeaderAccessor.addNativeHeader() may add to it
      List<String> values = new ArrayList<>(1);
      values.add(value);
      map.put(key, values);
    }
  }
}
