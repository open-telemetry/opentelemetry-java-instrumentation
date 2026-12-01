/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkastreams.v0_11;

import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class KafkaStreamsInstrumentationModule extends InstrumentationModule {
  public KafkaStreamsInstrumentationModule() {
    super("kafka-streams-0.11", "kafka-streams", "kafka");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new PartitionGroupInstrumentation(),
        new RecordDeserializerInstrumentation(),
        new SourceNodeRecordDeserializerInstrumentation(),
        new StandbyTaskInstrumentation(),
        new StreamTaskInstrumentation(),
        new StreamThreadInstrumentation("consumer"),
        new StreamThreadInstrumentation("mainConsumer"));
  }
}
