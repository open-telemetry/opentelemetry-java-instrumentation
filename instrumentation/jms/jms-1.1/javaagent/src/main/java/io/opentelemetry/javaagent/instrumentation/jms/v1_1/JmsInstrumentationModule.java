/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jms.v1_1;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class JmsInstrumentationModule extends InstrumentationModule {
  public JmsInstrumentationModule() {
    super("jms-1.1", "jms");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new JmsSessionInstrumentation(),
            new JmsMessageConsumerInstrumentation(),
            new JmsMessageListenerInstrumentation(),
            new JmsMessageProducerInstrumentation(),
            new JmsProducerInstrumentation(),
            new JmsConsumerInstrumentation()));
  }
}
