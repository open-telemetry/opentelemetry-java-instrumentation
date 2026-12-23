/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.integration.v4_1;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.OpenTelemetry;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.GenericMessage;

class OptionalLookupTest {

  @Test
  void ordinaryChannelDoesNotProbeSpringCloudStream() throws Exception {
    List<String> lookups = new ArrayList<>();
    String packageName = SpringIntegrationTelemetry.class.getPackage().getName() + ".";
    URL classes =
        SpringIntegrationTelemetry.class.getProtectionDomain().getCodeSource().getLocation();
    try (URLClassLoader loader =
        new URLClassLoader(new URL[] {classes}, getClass().getClassLoader()) {
          @Override
          protected synchronized Class<?> loadClass(String name, boolean resolve)
              throws ClassNotFoundException {
            if (name.startsWith("org.springframework.cloud.stream.")) {
              lookups.add(name);
              throw new ClassNotFoundException(name);
            }
            if (name.startsWith(packageName)) {
              Class<?> loaded = findLoadedClass(name);
              if (loaded == null) {
                loaded = findClass(name);
              }
              if (resolve) {
                resolveClass(loaded);
              }
              return loaded;
            }
            return super.loadClass(name, resolve);
          }
        }) {
      Class<?> telemetryClass = loader.loadClass(SpringIntegrationTelemetry.class.getName());
      Object telemetry =
          telemetryClass
              .getMethod("create", OpenTelemetry.class)
              .invoke(null, OpenTelemetry.noop());
      ChannelInterceptor interceptor =
          (ChannelInterceptor)
              telemetryClass.getMethod("createChannelInterceptor").invoke(telemetry);
      DirectChannel channel = new DirectChannel();
      Message<?> message = interceptor.preSend(new GenericMessage<>("test"), channel);
      interceptor.afterSendCompletion(message, channel, true, null);

      assertThat(lookups).isEmpty();
    }
  }
}
