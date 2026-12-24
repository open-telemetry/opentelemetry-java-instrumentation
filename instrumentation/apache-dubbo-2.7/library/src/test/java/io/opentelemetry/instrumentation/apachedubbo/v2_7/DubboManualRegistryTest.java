/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7;

import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static java.util.Collections.singletonMap;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.apachedubbo.v2_7.impl.HelloServiceImpl;
import io.opentelemetry.instrumentation.testing.junit.LibraryInstrumentationExtension;
import io.opentelemetry.sdk.trace.data.StatusData;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeoutException;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.common.extension.ExtensionLoader;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcException;
import org.apache.dubbo.rpc.service.GenericService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

class DubboManualRegistryTest extends AbstractDubboRegistryTest {

  private static final String CLIENT_FILTER_NAME = "otelManualClient";
  private static final String SERVER_TRACING_PARAMETER = "example.otel.tracing";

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

  @Test
  void doesNotActivateProviderFilterWithoutOptIn() {
    URL url = new URL("dubbo", "localhost", 20880);
    assertThat(
            ExtensionLoader.getExtensionLoader(Filter.class)
                .getActivateExtension(url, "service.filter", "provider"))
        .noneMatch(ManualServerFilter.class::isInstance);
  }

  @Test
  @Override
  void testRegistryModeServerAddress()
      throws ReflectiveOperationException,
          InterruptedException,
          ExecutionException,
          TimeoutException {
    CountDownLatch firstCallEntered = new CountDownLatch(1);
    CountDownLatch releaseFirstCall = new CountDownLatch(1);
    GenericService service =
        startRegistryService(
            new HelloServiceImpl() {
              @Override
              public String hello(String value) {
                if ("first".equals(value)) {
                  firstCallEntered.countDown();
                  try {
                    releaseFirstCall.await();
                  } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                  }
                }
                return value;
              }
            });

    CompletableFuture<Void> firstCall =
        CompletableFuture.runAsync(() -> invokeHello(service, "first"));
    try {
      assertThat(firstCallEntered.await(30, SECONDS)).isTrue();
      assertThatThrownBy(() -> invokeHello(service, "second"))
          .isInstanceOf(RpcException.class)
          .hasMessageContaining("service using threads greater than");

      testing.waitAndAssertTraces(trace ->
          trace.hasSpansSatisfyingExactly(
              span -> span.hasKind(SpanKind.CLIENT).hasNoParent(),
              span ->
                  span.hasKind(SpanKind.SERVER)
                      .hasParent(trace.getSpan(0))
                      .hasStatus(StatusData.error())
                      .hasAttribute(ERROR_TYPE, RpcException.class.getName())));

      testing.waitAndAssertMetrics(
          "io.opentelemetry.apache-dubbo-2.7",
          metric ->
              metric
                  .hasName("rpc.server.call.duration")
                  .hasHistogramPointsSatisfying(point ->
                      point.hasCount(1).hasAttribute(ERROR_TYPE, RpcException.class.getName())));
    } finally {
      releaseFirstCall.countDown();
      firstCall.get(30, SECONDS);
    }

    testing.clearData();
    assertRegistryModeServerAddress(service);
  }

  private static Object invokeHello(GenericService service, String value) {
    return service.$invoke("hello", new String[] {String.class.getName()}, new Object[] {value});
  }

  @Override
  protected LibraryInstrumentationExtension testing() {
    return testing;
  }

  @Override
  protected void configureService(ServiceConfig<?> service) {
    service.setParameters(singletonMap(SERVER_TRACING_PARAMETER, "true"));
    service.setExecutes(1);
  }

  @Override
  protected void configureReference(ReferenceConfig<?> reference) {
    reference.setFilter(CLIENT_FILTER_NAME);
    reference.setRetries(0);
  }

  public static final class ManualClientFilter implements Filter {
    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
      return clientFilter.invoke(invoker, invocation);
    }
  }

  @Activate(group = "provider", value = SERVER_TRACING_PARAMETER, order = -1)
  public static final class ManualServerFilter implements Filter {
    @Override
    public Result invoke(Invoker<?> invoker, Invocation invocation) {
      return serverFilter.invoke(invoker, invocation);
    }
  }
}
