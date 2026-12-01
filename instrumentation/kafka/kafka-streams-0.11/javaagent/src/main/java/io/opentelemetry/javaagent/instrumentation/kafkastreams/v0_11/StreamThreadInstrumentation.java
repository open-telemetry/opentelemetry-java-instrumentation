/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkastreams.v0_11;

import static io.opentelemetry.javaagent.bootstrap.kafka.KafkaClientsConsumerProcessTracing.currentFrameworkConsumer;
import static io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient;
import static net.bytebuddy.matcher.ElementMatchers.declaresField;
import static net.bytebuddy.matcher.ElementMatchers.isDeclaredBy;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.kafka.clients.consumer.ConsumerRecords;

class StreamThreadInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.apache.kafka.streams.processor.internals.StreamThread");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    // The main consumer field was renamed; bind only the advice matching this version.
    transformer.applyAdviceToMethod(
        named("pollRequests")
            .and(isDeclaredBy(declaresField(named("consumer"))))
            .and(returns(named("org.apache.kafka.clients.consumer.ConsumerRecords"))),
        getClass().getName() + "$PollRequestsAdvice");
    transformer.applyAdviceToMethod(
        named("pollRequests")
            .and(isDeclaredBy(declaresField(named("mainConsumer"))))
            .and(returns(named("org.apache.kafka.clients.consumer.ConsumerRecords"))),
        getClass().getName() + "$MainConsumerPollRequestsAdvice");
    transformer.applyAdviceToMethod(
        named("maybeUpdateStandbyTasks"), getClass().getName() + "$StandbyTaskUpdateAdvice");
  }

  @SuppressWarnings("unused")
  public static class PollRequestsAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static @Nullable Object onEnter(@Advice.FieldValue("consumer") Object consumer) {
      return currentFrameworkConsumer().set(consumer);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable Object previousConsumer,
        @Advice.Return @Nullable ConsumerRecords<?, ?> records) {
      currentFrameworkConsumer().restore(previousConsumer);
      if (records != null) {
        markProcessingOwnedOutsideKafkaClient(records);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class MainConsumerPollRequestsAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static @Nullable Object onEnter(@Advice.FieldValue("mainConsumer") Object consumer) {
      return currentFrameworkConsumer().set(consumer);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable Object previousConsumer,
        @Advice.Return @Nullable ConsumerRecords<?, ?> records) {
      currentFrameworkConsumer().restore(previousConsumer);
      if (records != null) {
        markProcessingOwnedOutsideKafkaClient(records);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class StandbyTaskUpdateAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static @Nullable Object onEnter(@Advice.FieldValue("restoreConsumer") Object consumer) {
      return currentFrameworkConsumer().set(consumer);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable Object previousConsumer) {
      currentFrameworkConsumer().restore(previousConsumer);
    }
  }
}
