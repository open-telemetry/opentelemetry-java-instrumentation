/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkastreams.v0_11;

import static io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaProcessingOwnershipUtil.markProcessingOwnedOutsideKafkaClient;
import static net.bytebuddy.matcher.ElementMatchers.declaresField;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;

import io.opentelemetry.javaagent.bootstrap.kafka.KafkaFrameworkPoll;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.kafka.clients.consumer.ConsumerRecords;

class StreamThreadInstrumentation implements TypeInstrumentation {

  private final String consumerField;

  StreamThreadInstrumentation(String consumerField) {
    this.consumerField = consumerField;
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.apache.kafka.streams.processor.internals.StreamThread")
        .and(declaresField(named(consumerField)));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    if ("consumer".equals(consumerField)) {
      transformer.applyAdviceToMethod(
          named("maybeUpdateStandbyTasks"), getClass().getName() + "$StandbyPollAdvice");
    }
    transformer.applyAdviceToMethod(
        named("pollRequests")
            .and(returns(named("org.apache.kafka.clients.consumer.ConsumerRecords"))),
        getClass().getName()
            + ("consumer".equals(consumerField)
                ? "$PollRequestsAdvice"
                : "$MainConsumerPollRequestsAdvice"));
  }

  @SuppressWarnings("unused")
  public static class StandbyPollAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object onEnter(@Advice.FieldValue("restoreConsumer") Object consumer) {
      return KafkaFrameworkPoll.currentConsumer().set(consumer);
    }

    @Advice.OnMethodExit(suppress = Throwable.class, onThrowable = Throwable.class, inline = false)
    public static void onExit(@Advice.Enter @Nullable Object previous) {
      KafkaFrameworkPoll.currentConsumer().restore(previous);
    }
  }

  @SuppressWarnings("unused")
  public static class PollRequestsAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object onEnter(@Advice.FieldValue("consumer") Object consumer) {
      return KafkaFrameworkPoll.currentConsumer().set(consumer);
    }

    @Advice.OnMethodExit(suppress = Throwable.class, onThrowable = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable Object previous,
        @Advice.Return @Nullable ConsumerRecords<?, ?> records) {
      KafkaFrameworkPoll.currentConsumer().restore(previous);
      if (records != null) {
        markProcessingOwnedOutsideKafkaClient(records);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class MainConsumerPollRequestsAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object onEnter(@Advice.FieldValue("mainConsumer") Object consumer) {
      return KafkaFrameworkPoll.currentConsumer().set(consumer);
    }

    @Advice.OnMethodExit(suppress = Throwable.class, onThrowable = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable Object previous,
        @Advice.Return @Nullable ConsumerRecords<?, ?> records) {
      KafkaFrameworkPoll.currentConsumer().restore(previous);
      if (records != null) {
        markProcessingOwnedOutsideKafkaClient(records);
      }
    }
  }
}
