/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.grpc.v1_6;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.StringValue;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import org.junit.jupiter.api.Test;

class BodySizeUtilTest {

  @Test
  void protobufMessage() {
    StringValue message = StringValue.newBuilder().setValue("hello").build();

    assertThat(BodySizeUtil.getBodySize(message)).isEqualTo((long) message.getSerializedSize());
  }

  @Test
  void messagesFromIsolatedLoaders() throws ReflectiveOperationException, IOException {
    StringValue message = StringValue.newBuilder().setValue("hello").build();
    URL[] urls = {StringValue.class.getProtectionDomain().getCodeSource().getLocation()};
    try (URLClassLoader firstLoader = new URLClassLoader(urls, null);
        URLClassLoader secondLoader = new URLClassLoader(urls, null)) {
      Object firstMessage = parseMessage(firstLoader, message.toByteArray());
      Object secondMessage = parseMessage(secondLoader, message.toByteArray());

      assertThat(BodySizeUtil.getBodySize(firstMessage))
          .isEqualTo((long) message.getSerializedSize());
      assertThat(BodySizeUtil.getBodySize(secondMessage))
          .isEqualTo((long) message.getSerializedSize());
      assertThat(BodySizeUtil.getBodySize(firstMessage))
          .isEqualTo((long) message.getSerializedSize());
    }
  }

  @Test
  void nonProtobufMessage() {
    assertThat(BodySizeUtil.getBodySize(new Object())).isNull();
    assertThat(BodySizeUtil.getBodySize(new Object())).isNull();
    assertThat(BodySizeUtil.getBodySize(StringValue.newBuilder())).isNull();
    assertThat(BodySizeUtil.getBodySize(null)).isNull();
  }

  private static Object parseMessage(ClassLoader loader, byte[] bytes)
      throws ReflectiveOperationException {
    return Class.forName(StringValue.class.getName(), false, loader)
        .getMethod("parseFrom", byte[].class)
        .invoke(null, (Object) bytes);
  }
}
