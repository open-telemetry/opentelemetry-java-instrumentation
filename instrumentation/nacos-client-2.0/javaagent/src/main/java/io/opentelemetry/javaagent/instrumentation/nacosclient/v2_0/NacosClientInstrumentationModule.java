/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.nacosclient.v2_0;

import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class NacosClientInstrumentationModule extends InstrumentationModule {

  public NacosClientInstrumentationModule() {
    super("nacos-client-2.0", "nacos-client");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new GrpcClientInstrumentation(),
        new GrpcConnectionInstrumentation(),
        new RpcClientInstrumentation(),
        new ServerCheckRequestInstrumentation());
  }

  @Override
  public boolean defaultEnabled() {
    return false;
  }
}
