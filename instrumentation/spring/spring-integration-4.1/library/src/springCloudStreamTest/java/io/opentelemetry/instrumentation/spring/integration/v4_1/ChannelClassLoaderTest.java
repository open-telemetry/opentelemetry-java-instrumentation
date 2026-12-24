/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.integration.v4_1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.spring.integration.v4_1.internal.SpringIntegrationHandoff;
import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.stream.messaging.DirectWithAttributesChannel;
import org.springframework.integration.amqp.inbound.AmqpInboundChannelAdapter;
import org.springframework.integration.channel.ExecutorChannel;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.GenericMessage;

class ChannelClassLoaderTest {

  @Test
  void resolvesChannelTypesThroughChannelLoader() throws ReflectiveOperationException, IOException {
    try (URLClassLoader loader = newHelperClassLoader(TracingChannelInterceptor.class)) {
      Class<?> interceptorClass = loader.loadClass(TracingChannelInterceptor.class.getName());
      Method channelType =
          interceptorClass.getDeclaredMethod(
              "getSpringCloudStreamChannelType", MessageChannel.class);
      channelType.setAccessible(true);
      DirectWithAttributesChannel channel = new DirectWithAttributesChannel();
      channel.setAttribute("type", "output");
      assertThat(channelType.invoke(null, channel)).isEqualTo("output");

      Method supportsInterception =
          interceptorClass.getDeclaredMethod("supportsHandlerInterception", MessageChannel.class);
      supportsInterception.setAccessible(true);
      assertThat(supportsInterception.invoke(null, new ExecutorChannel(Runnable::run)))
          .isEqualTo(true);
      assertThat(supportsInterception.invoke(null, channel)).isEqualTo(false);
    }
  }

  @Test
  void resolvesAmqpAdapterThroughEndpointLoader() throws ReflectiveOperationException, IOException {
    try (URLClassLoader loader = newHelperClassLoader(SpringIntegrationHandoff.class)) {
      Class<?> handoffClass = loader.loadClass(SpringIntegrationHandoff.class.getName());
      Method enterLowerProcessing = handoffClass.getMethod("enterLowerProcessing", Context.class);
      Method exitLowerProcessing = handoffClass.getMethod("exitLowerProcessing", Object.class);
      Method enter = handoffClass.getMethod("enter", Object.class, Message.class);
      Method exit = handoffClass.getMethod("exit", Object.class);
      Method isCurrent = handoffClass.getMethod("isCurrent", Message.class);
      Message<?> message = new GenericMessage<>("test");
      Object lowerState = enterLowerProcessing.invoke(null, Context.root());
      try {
        assertThat(enter.invoke(null, new Object(), message)).isNull();
        Object state = enter.invoke(null, mock(AmqpInboundChannelAdapter.class), message);
        try {
          assertThat(state).isNotNull();
          assertThat(isCurrent.invoke(null, message)).isEqualTo(true);
        } finally {
          exit.invoke(null, state);
        }
        assertThat(isCurrent.invoke(null, message)).isEqualTo(false);
      } finally {
        exitLowerProcessing.invoke(null, lowerState);
      }
    }
  }

  private static URLClassLoader newHelperClassLoader(Class<?> helperClass) {
    String helperName = helperClass.getName();
    URL helpers = helperClass.getProtectionDomain().getCodeSource().getLocation();
    return new URLClassLoader(new URL[] {helpers}, ChannelClassLoaderTest.class.getClassLoader()) {
      @Override
      protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
          if (name.equals("org.springframework.cloud.stream.messaging.DirectWithAttributesChannel")
              || name.equals("org.springframework.integration.channel.AbstractExecutorChannel")
              || name.equals(
                  "org.springframework.integration.amqp.inbound.AmqpInboundChannelAdapter")) {
            throw new ClassNotFoundException(name);
          }
          if (name.equals(helperName) || name.startsWith(helperName + "$")) {
            Class<?> type = findLoadedClass(name);
            if (type == null) {
              type = findClass(name);
            }
            if (resolve) {
              resolveClass(type);
            }
            return type;
          }
          return super.loadClass(name, resolve);
        }
      }
    };
  }
}
