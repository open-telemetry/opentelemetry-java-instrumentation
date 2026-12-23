/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7;

import static org.assertj.core.api.Assertions.assertThat;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import org.apache.dubbo.common.extension.ExtensionLoader;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class DubboManualRegistryTest extends AbstractDubboRegistryTest {

  private static final String CLIENT_FILTER_NAME = "otelManualClient";
  private static final String SERVER_FILTER_NAME = "otelManualServer";

  @RegisterExtension
  static final LibraryInstrumentationExtension testing = LibraryInstrumentationExtension.create();

  private static Filter clientFilter;
  private static Filter serverFilter;

  @BeforeAll
  static void createFilters() {
    GlobalOpenTelemetry.resetForTest();
    GlobalOpenTelemetry.set(OpenTelemetry.noop());

    DubboTelemetry telemetry = DubboTelemetry.create(testing.getOpenTelemetry());
    clientFilter = telemetry.newClientFilter();
    serverFilter = telemetry.newServerFilter();
  }

  @AfterAll
  static void restoreGlobalOpenTelemetry() {
    GlobalOpenTelemetry.resetForTest();
    GlobalOpenTelemetry.set(testing.getOpenTelemetrySdk());
  }

  @Test
  void doesNotRegisterAutomaticTracingFilters() {
    assertThat(ExtensionLoader.getExtensionLoader(Filter.class).getSupportedExtensions())
        .doesNotContain("opentelemetryclient", "opentelemetryserver");
  }

  @Override
  protected LibraryInstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected void configureService(ServiceConfig<?> service) {
    service.setFilter(SERVER_FILTER_NAME);
  }

  @Override
  protected void configureReference(ReferenceConfig<?> reference) {
    reference.setFilter(CLIENT_FILTER_NAME);
  }

  public static final class ManualClientFilter implements Filter {

    public ManualClientFilter() {}

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
      return clientFilter.invoke(invoker, invocation);
    }
  }

  public static final class ManualServerFilter implements Filter {

    public ManualServerFilter() {}

    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
      return serverFilter.invoke(invoker, invocation);
    }
  }
}
