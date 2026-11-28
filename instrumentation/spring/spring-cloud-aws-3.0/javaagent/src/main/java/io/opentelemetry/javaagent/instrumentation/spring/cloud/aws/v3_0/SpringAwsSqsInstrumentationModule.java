/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.cloud.aws.v3_0;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class SpringAwsSqsInstrumentationModule extends InstrumentationModule {

  public SpringAwsSqsInstrumentationModule() {
    super("spring-cloud-aws-3.0", "spring-cloud-aws");
  }

  @Override
  public boolean isHelperClass(String className) {
    return className.startsWith("io.opentelemetry.contrib.awsxray.");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new AbstractMessageConvertingMessageSourceInstrumentation(),
            new MessageListenerExecutionStageInstrumentation(),
            new SqsTemplateInstrumentation(),
            new AcknowledgementExecutionContextInstrumentation(),
            new MessageHeaderUtilsInstrumentation()));
  }
}
