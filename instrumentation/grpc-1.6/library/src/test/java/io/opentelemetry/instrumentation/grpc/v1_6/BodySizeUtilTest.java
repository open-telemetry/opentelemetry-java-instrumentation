/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.StringValue;
import io.opentelemetry.instrumentation.api.internal.cache.Cache;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import org.junit.jupiter.api.Test;

class BodySizeUtilTest {

  @Test
  void messagesFromIsolatedLoaders() throws ReflectiveOperationException, IOException {
    StringValue message = StringValue.newBuilder().setValue("hello").build();
    long expectedSize = message.getSerializedSize();
    URL[] urls = {StringValue.class.getProtectionDomain().getCodeSource().getLocation()};
    try (URLClassLoader firstLoader = new URLClassLoader(urls, null);
        URLClassLoader secondLoader = new URLClassLoader(urls, null)) {
      Object firstMessage = parseMessage(firstLoader, message.toByteArray());
      Object secondMessage = parseMessage(secondLoader, message.toByteArray());

      assertThat(BodySizeUtil.getBodySize(firstMessage)).isEqualTo(expectedSize);
      assertThat(BodySizeUtil.getBodySize(secondMessage)).isEqualTo(expectedSize);
      assertThat(BodySizeUtil.getBodySize(firstMessage)).isEqualTo(expectedSize);
    }
  }

  @Test
  void messageSizeWithoutClassValue() throws ReflectiveOperationException, IOException {
    URL[] helperUrls = {
      BodySizeUtil.class.getProtectionDomain().getCodeSource().getLocation(),
      Cache.class.getProtectionDomain().getCodeSource().getLocation()
    };
    try (URLClassLoader helperLoader =
        new URLClassLoader(helperUrls, null) {
          @Override
          protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.equals("java.lang.ClassValue")) {
              throw new ClassNotFoundException(name);
            }
            return super.loadClass(name, resolve);
          }
        }) {
      Class<?> helper = helperLoader.loadClass(BodySizeUtil.class.getName());
      Method getBodySize = helper.getDeclaredMethod("getBodySize", Object.class);
      getBodySize.setAccessible(true);
      StringValue message = StringValue.newBuilder().setValue("hello").build();
      assertThat(getBodySize.invoke(null, message)).isEqualTo((long) message.getSerializedSize());
    }
  }

  private static Object parseMessage(ClassLoader loader, byte[] bytes)
      throws ReflectiveOperationException {
    return Class.forName(StringValue.class.getName(), false, loader)
        .getMethod("parseFrom", byte[].class)
        .invoke(null, (Object) bytes);
  }
}
