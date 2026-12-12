/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.ibmmq.v9_3;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;

import io.opentelemetry.instrumentation.api.internal.SpanKey;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.ibmmq.common.IbmMqQmidSupport;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

public class IbmMqJakartaJmsProducerInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("com.ibm.msg.client.jakarta.jms.JmsMessageProducer");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("com.ibm.msg.client.jakarta.jms.JmsMessageProducer"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("send").and(isPublic()), getClass().getName() + "$SendAdvice");
  }

  @SuppressWarnings("unused")
  public static class SendAdvice {

    // This module's order() installs it after the generic JMS instrumentation, whose entry advice
    // has therefore already opened the producer span and made it current by the time this runs.
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static void onEnter(@Advice.This Object producer) {
      if (!IbmMqQmidSupport.enabled()) {
        return;
      }
      // The type matcher only reaches IBM's own producer implementation, so the messaging
      // system is known here even when the identifier read fails.
      IbmMqQmidSupport.stampMessagingSystem(SpanKey.PRODUCER);
      String qmid = IbmMqJakartaJmsQmid.readQmid(producer);
      if (qmid == null) {
        return;
      }
      IbmMqQmidSupport.stampMessagingSpan(SpanKey.PRODUCER, qmid);
    }
  }
}
