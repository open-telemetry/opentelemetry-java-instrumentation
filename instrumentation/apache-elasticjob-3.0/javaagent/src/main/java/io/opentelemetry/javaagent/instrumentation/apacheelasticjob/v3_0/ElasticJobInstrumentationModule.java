/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.apacheelasticjob.v3_0;

import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class ElasticJobInstrumentationModule extends InstrumentationModule {

  public ElasticJobInstrumentationModule() {
    super("apache-elasticjob-3.0", "apache-elasticjob");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new SimpleJobExecutorInstrumentation(),
            new DataflowJobExecutorInstrumentation(),
            new ScriptJobExecutorInstrumentation(),
            new HttpJobExecutorInstrumentation()));
  }
}
