/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17;

import java.util.List;
import javax.annotation.Nullable;
import org.apache.logging.log4j.core.ContextDataInjector;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.util.StringMap;

public final class ContextDataInjectorBridge {
  public static StringMap injectContextData(
      ContextDataInjector injector,
      @Nullable List<Property> properties,
      @Nullable StringMap reusable) {
    return ContextDataInjectorHelper.injectCustomContextData(injector, properties, reusable);
  }

  private ContextDataInjectorBridge() {}
}
