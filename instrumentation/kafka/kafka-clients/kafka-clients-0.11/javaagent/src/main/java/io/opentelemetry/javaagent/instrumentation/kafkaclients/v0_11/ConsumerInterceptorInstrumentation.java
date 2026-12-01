/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static net.bytebuddy.matcher.ElementMatchers.named;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.kafka.clients.consumer.ConsumerRecords;

class ConsumerInterceptorInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("org.apache.kafka.clients.consumer.ConsumerInterceptor");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("org.apache.kafka.clients.consumer.ConsumerInterceptor"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("onConsume")
            .and(takesArguments(named("org.apache.kafka.clients.consumer.ConsumerRecords"))),
        getClass().getName() + "$OnConsumeAdvice");
  }

  @SuppressWarnings("unused")
  public static class OnConsumeAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static boolean onEnter(@Advice.Argument(0) ConsumerRecords<?, ?> records) {
      return KafkaProcessingOwnershipUtil.markInterceptorInput(records);
    }

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter boolean owned, @Advice.Return @Nullable ConsumerRecords<?, ?> records) {
      if (owned && records != null) {
        KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient(records);
      }
    }
  }
}
