/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.apachedubbo.v2_7.internal;

import static java.util.Collections.singletonList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Proxy;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcException;
import org.apache.dubbo.rpc.RpcInvocation;
import org.apache.dubbo.rpc.cluster.Cluster;
import org.apache.dubbo.rpc.cluster.Directory;
import org.apache.dubbo.rpc.cluster.directory.StaticDirectory;
import org.apache.dubbo.rpc.cluster.support.wrapper.MockClusterInvoker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RegistryCapturingClusterWrapperTest {

  private static final URL DUMMY_URL =
      URL.valueOf("dubbo://192.168.1.100:20880/com.example.Service");
  private static final String REGISTRY_ADDRESS = "zookeeper://localhost:2181";

  @Test
  void wrapsRegularInvokerWithJdkProxy() {
    NoopInvoker delegate = new NoopInvoker(DUMMY_URL);

    Invoker<Object> wrapped = RegistryCapturingInvoker.wrap(delegate, REGISTRY_ADDRESS);

    assertThat(Proxy.isProxyClass(wrapped.getClass())).isTrue();
    assertThat(wrapped.getUrl()).isSameAs(DUMMY_URL);
    assertThat(wrapped.invoke(new RpcInvocation())).isNull();
    assertThat(delegate.capturedRegistryAddress).isEqualTo(REGISTRY_ADDRESS);
    assertThat(DubboRegistryUtil.extractRegistryAddress(new RpcInvocation())).isNull();
  }

  @Test
  void joinWrapsStaticDirectoryWithoutRegistry() {
    NoopInvoker innerInvoker = new NoopInvoker(DUMMY_URL);
    RegistryCapturingClusterWrapper wrapper =
        new RegistryCapturingClusterWrapper(new FakeCluster(innerInvoker));
    StubInvoker stub = new StubInvoker(DUMMY_URL);
    StaticDirectory<Object> staticDir = new StaticDirectory<>(singletonList(stub));

    Invoker<Object> out = wrapper.join(staticDir);
    assertThat(out.getUrl()).isSameAs(DUMMY_URL);
    assertThat(out.invoke(new RpcInvocation())).isNull();
    assertThat(innerInvoker.capturedRegistryAddress).isNull();
    assertThat(DubboRegistryUtil.extractRegistryAddress(new RpcInvocation())).isNull();
  }

  @ParameterizedTest
  @CsvSource({"false, false", "false, true", "true, false", "true, true"})
  void masksEnclosingRegistryForStaticDirectory(boolean mockCluster, boolean innerThrows) {
    RpcException failure = new RpcException("expected");
    NoopInvoker innerInvoker =
        new NoopInvoker(DUMMY_URL) {
          @Override
          public Result invoke(Invocation invocation) {
            Result result = super.invoke(invocation);
            assertThat(DubboRegistryUtil.extractRegistryAddress((RpcInvocation) invocation))
                .isNull();
            if (innerThrows) {
              throw failure;
            }
            return result;
          }
        };
    StaticDirectory<Object> directory =
        new StaticDirectory<>(singletonList(new StubInvoker(DUMMY_URL)));
    Invoker<Object> clusterInvoker =
        mockCluster ? new MockClusterInvoker<>(directory, innerInvoker) : innerInvoker;
    Invoker<Object> inner =
        new RegistryCapturingClusterWrapper(new FakeCluster(clusterInvoker)).join(directory);
    if (mockCluster) {
      assertThat(inner).isInstanceOf(MockClusterInvoker.class);
    }
    NoopInvoker outerInvoker =
        new NoopInvoker(DUMMY_URL) {
          @Override
          public Result invoke(Invocation invocation) {
            assertThat(DubboRegistryUtil.extractRegistryAddress((RpcInvocation) invocation))
                .isEqualTo(REGISTRY_ADDRESS);
            RpcInvocation innerInvocation = new RpcInvocation();
            innerInvocation.setMethodName("echo");
            if (innerThrows) {
              assertThatThrownBy(() -> inner.invoke(innerInvocation)).isSameAs(failure);
            } else {
              inner.invoke(innerInvocation);
            }
            return super.invoke(invocation);
          }
        };

    RegistryCapturingInvoker.wrap(outerInvoker, REGISTRY_ADDRESS).invoke(new RpcInvocation());

    assertThat(innerInvoker.capturedRegistryAddress).isNull();
    assertThat(outerInvoker.capturedRegistryAddress).isEqualTo(REGISTRY_ADDRESS);
    assertThat(DubboRegistryUtil.extractRegistryAddress(new RpcInvocation())).isNull();
  }

  /**
   * Fake {@link Cluster} that provides both the Dubbo 2.7 {@code join(Directory)} and 3.0.4+ {@code
   * join(Directory, boolean)} signatures, following the same pattern as {@link
   * RegistryCapturingClusterWrapper}.
   */
  @SuppressWarnings("unchecked")
  private static class FakeCluster implements Cluster {
    private final Invoker<?> invoker;

    FakeCluster(Invoker<?> invoker) {
      this.invoker = invoker;
    }

    // Dubbo 2.7 signature
    // @Override — present in 2.7, removed in 3.0.4+
    @SuppressWarnings({"MissingOverride", "UnusedMethod", "UnusedVariable", "EffectivelyPrivate"})
    public <T> Invoker<T> join(Directory<T> directory) {
      return (Invoker<T>) invoker;
    }

    // Dubbo 3.0.4+ signature
    // @Override — present in 3.0.4+, absent in 2.7
    @SuppressWarnings({"MissingOverride", "UnusedMethod", "UnusedVariable", "EffectivelyPrivate"})
    public <T> Invoker<T> join(Directory<T> directory, boolean buildFilterChain) {
      return (Invoker<T>) invoker;
    }
  }

  private static class NoopInvoker implements Invoker<Object> {
    private final URL url;
    private String capturedRegistryAddress;

    NoopInvoker(URL url) {
      this.url = url;
    }

    @Override
    public Class<Object> getInterface() {
      return Object.class;
    }

    @Override
    public Result invoke(Invocation invocation) {
      capturedRegistryAddress =
          DubboRegistryUtil.extractRegistryAddress((RpcInvocation) invocation);
      return null;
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

  private static class StubInvoker implements Invoker<Object> {
    private final URL url;

    StubInvoker(URL url) {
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
