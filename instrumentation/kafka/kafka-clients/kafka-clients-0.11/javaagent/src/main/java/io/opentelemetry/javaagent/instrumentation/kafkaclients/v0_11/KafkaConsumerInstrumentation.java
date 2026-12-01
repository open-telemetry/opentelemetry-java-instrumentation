/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType.RECEIVE;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetrySignal.CONSUMED_MESSAGES;
import static io.opentelemetry.javaagent.bootstrap.kafka.KafkaClientsConsumerProcessTracing.currentFrameworkConsumer;
import static io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaProcessingOwnershipUtil.currentBookkeepingBatch;
import static io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaSingletons.consumerReceiveInstrumenter;
import static io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11.KafkaSingletons.recordTelemetry;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.internal.InstrumenterUtil;
import io.opentelemetry.instrumentation.api.internal.Timer;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContext;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaConsumerContextUtil;
import io.opentelemetry.instrumentation.kafkaclients.common.v0_11.internal.KafkaReceiveRequest;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;

class KafkaConsumerInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.apache.kafka.clients.consumer.KafkaConsumer");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("poll")
            .and(isPublic())
            .and(takesArguments(1))
            .and(returns(named("org.apache.kafka.clients.consumer.ConsumerRecords"))),
        getClass().getName() + "$PollAdvice");
  }

  @SuppressWarnings("unused")
  public static class PollAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Timer onEnter() {
      return Timer.start();
    }

    @Advice.OnMethodExit(suppress = Throwable.class, onThrowable = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter Timer timer,
        @Advice.This Consumer<?, ?> consumer,
        @Advice.Return @Nullable ConsumerRecords<?, ?> records,
        @Advice.Thrown @Nullable Throwable error) {

      // don't create spans when no records were received
      if (records == null || records.isEmpty()) {
        return;
      }

      Context parentContext = KafkaConsumerContextUtil.withoutLeakedProcessSpan(Context.current());
      Context spanSuppressionContext =
          KafkaConsumerContextUtil.spanSuppressionContext(parentContext);
      KafkaReceiveRequest request = KafkaReceiveRequest.create(records, consumer);

      // Suppress only this batch while attaching poll context and recording receive telemetry.
      ConsumerRecords<?, ?> previous = currentBookkeepingBatch().set(records);
      try {
        boolean receiveOperationStarted = false;
        if (consumerReceiveInstrumenter().shouldStart(spanSuppressionContext, request)) {
          InstrumenterUtil.startAndEnd(
              consumerReceiveInstrumenter(),
              parentContext,
              request,
              null,
              error,
              timer.startTime(),
              timer.now());
          receiveOperationStarted = true;
        }

        Context processParentContext =
            KafkaConsumerContextUtil.withReceiveOperation(parentContext, receiveOperationStarted);
        KafkaConsumerContext consumerContext =
            KafkaConsumerContextUtil.create(processParentContext, consumer);
        // we're attaching the consumer to the records to be able to retrieve things like consumer
        // group or clientId later
        KafkaConsumerContextUtil.set(records, consumerContext);

        for (ConsumerRecord<?, ?> record : KafkaConsumerContextUtil.getRecords(records)) {
          KafkaConsumerContextUtil.set(record, consumerContext);
          // The receive span covers the whole batch, so record only the per-message counter here.
          if (receiveOperationStarted) {
            recordTelemetry().add(record, RECEIVE, CONSUMED_MESSAGES);
          }
        }
        KafkaProcessingOwnershipUtil.recordPoll(
            records, consumer != currentFrameworkConsumer().get());
      } finally {
        currentBookkeepingBatch().restore(previous);
      }
    }
  }
}
