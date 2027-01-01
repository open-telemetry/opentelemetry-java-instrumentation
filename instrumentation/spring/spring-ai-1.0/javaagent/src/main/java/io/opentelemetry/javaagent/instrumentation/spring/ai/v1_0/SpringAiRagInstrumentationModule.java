/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

/**
 * Separate from {@link SpringAiInstrumentationModule} because the instrumented types are in the
 * optional {@code spring-ai-rag} artifact.
 */
@AutoService(InstrumentationModule.class)
public class SpringAiRagInstrumentationModule extends InstrumentationModule {

  public SpringAiRagInstrumentationModule() {
    super("spring-ai-1.0", "spring-ai");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new DocumentRetrieverInstrumentation(), new VectorStoreDocumentRetrieverInstrumentation());
  }
}
