/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import io.opentelemetry.instrumentation.apachedubbo.v2_7.internal.DubboRegistryUtil;
import java.util.stream.Stream;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.registry.Registry;
import org.apache.dubbo.registry.support.AbstractRegistry;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcInvocation;
import org.apache.dubbo.rpc.cluster.Directory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class DubboRegistryUtilTest {

  private static final URL DUMMY_URL =
      URL.valueOf("dubbo://192.168.1.100:20880/com.example.Service");

  @ParameterizedTest
  @MethodSource("serviceTargetProvider")
  void buildServiceTarget(String urlString, String expected) {
    assertThat(DubboRegistryUtil.buildServiceTarget(URL.valueOf(urlString))).isEqualTo(expected);
  }

  static Stream<Arguments> serviceTargetProvider() {
    return Stream.of(
        Arguments.of(
            "dubbo://192.168.1.100:20880/com.example.HelloService", "com.example.HelloService"),
        Arguments.of(
            "dubbo://192.168.1.100:20880/com.example.HelloService?version=2.0.0",
            "com.example.HelloService:2.0.0"),
        Arguments.of(
            "dubbo://192.168.1.100:20880/com.example.HelloService?version=2.0.0&group=gray",
            "com.example.HelloService:2.0.0:gray"),
        Arguments.of(
            "dubbo://192.168.1.100:20880/com.example.HelloService?group=gray",
            "com.example.HelloService::gray"),
        Arguments.of(
            "dubbo://192.168.1.100:20880/com.example.HelloService?version=&group=",
            "com.example.HelloService"),
        Arguments.of("dubbo://192.168.1.100:20880/", ""),
        Arguments.of("dubbo://192.168.1.100:20880", ""));
  }

  @Test
  void extractRegistryAddressReturnsNullWhenNoInvoker() {
    RpcInvocation invocation = new RpcInvocation();
    assertThat(DubboRegistryUtil.extractRegistryAddress(invocation)).isNull();
  }

  @Test
  void extractRegistryAddressThroughFieldsWithNonPublicRegistry() {
    // Use a non-public implementation outside DubboRegistryUtil's package.
    Registry registry =
        new AbstractRegistry(URL.valueOf("zookeeper://10.0.0.1:2181?file=false&file-cache=false")) {
          @Override
          public boolean isAvailable() {
            return true;
          }
        };
    try {
      MockableRegistryDirectory directory = mock(MockableRegistryDirectory.class);
      directory.registry = registry;
      RpcInvocation invocation = new RpcInvocation();
      invocation.setInvoker(new FieldOnlyClusterInvoker(directory, DUMMY_URL));
      assertThat(DubboRegistryUtil.extractRegistryAddress(invocation))
          .isEqualTo("zookeeper://10.0.0.1:2181");
    } finally {
      registry.destroy();
    }
  }

  @SuppressWarnings("UnusedVariable")
  abstract static class MockableRegistryDirectory implements Directory<Object> {
    Registry registry;
  }

  @SuppressWarnings({"unused", "EffectivelyPrivate"})
  private static class FieldOnlyClusterInvoker implements Invoker<Object> {
    private final Directory<?> directory;
    private final URL url;

    FieldOnlyClusterInvoker(Directory<?> directory, URL url) {
      this.directory = directory;
      this.url = url;
    }

    @Override
    public Class<Object> getInterface() {
      return Object.class;
    }

    @Override
    public Result invoke(Invocation invocation) {
      throw new UnsupportedOperationException();
    }

    @Override
    public URL getUrl() {
      return url;
    }

    @Override
    public boolean isAvailable() {
      return true;
    }

    @Override
    public void destroy() {}
  }
}
