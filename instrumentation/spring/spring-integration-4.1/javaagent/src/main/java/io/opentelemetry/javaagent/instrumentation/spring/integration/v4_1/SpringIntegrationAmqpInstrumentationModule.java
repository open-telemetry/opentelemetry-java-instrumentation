/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.integration.v4_1;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Collections.singletonList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class SpringIntegrationAmqpInstrumentationModule extends InstrumentationModule {

  public SpringIntegrationAmqpInstrumentationModule() {
    super("spring-integration-4.1", "spring-integration");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // this instrumentation module targets org.springframework.integration:spring-integration-amqp
    return hasClassesNamed(
        "org.springframework.messaging.support.ExecutorChannelInterceptor",
        "org.springframework.integration.amqp.inbound.AmqpInboundChannelAdapter",
        "org.springframework.amqp.core.Message",
        "com.rabbitmq.client.Channel");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return singletonList(new AmqpInboundChannelAdapterInstrumentation());
  }
}
