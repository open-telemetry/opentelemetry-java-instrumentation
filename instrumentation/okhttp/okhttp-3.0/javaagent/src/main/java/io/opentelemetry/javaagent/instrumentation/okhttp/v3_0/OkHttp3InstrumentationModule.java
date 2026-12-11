/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.okhttp.v3_0;

import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class OkHttp3InstrumentationModule extends InstrumentationModule {

  public OkHttp3InstrumentationModule() {
    super("okhttp-3.0", "okhttp");
  }

  @Override
  public List<String> getAdditionalHelperClassNames() {
    return singletonList(
        "io.opentelemetry.instrumentation.okhttp.v3_0.internal.LegacyDuplexContextRequestBody");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(new OkHttp3Instrumentation(), new OkHttp3DispatcherInstrumentation());
  }
}
