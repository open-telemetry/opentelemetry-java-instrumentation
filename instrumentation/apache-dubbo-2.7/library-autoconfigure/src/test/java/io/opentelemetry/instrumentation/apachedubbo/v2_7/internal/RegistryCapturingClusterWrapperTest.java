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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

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
    RpcInvocation invocation = new RpcInvocation();
    assertThat(wrapped.invoke(invocation)).isNull();
    assertThat(delegate.capturedRegistryAddress).isEqualTo(REGISTRY_ADDRESS);
    assertThat(DubboRegistryUtil.extractRegistryAddress(invocation)).isNull();
  }

  @Test
  void joinDoesNotWrapStaticDirectory() {
    Invoker<Object> innerInvoker = new NoopInvoker(DUMMY_URL);
    RegistryCapturingClusterWrapper wrapper =
        new RegistryCapturingClusterWrapper(new FakeCluster(innerInvoker));
    StubInvoker stub = new StubInvoker(DUMMY_URL);
    StaticDirectory<Object> staticDir = new StaticDirectory<>(singletonList(stub));

    Invoker<Object> out = wrapper.join(staticDir);
    assertThat(out).isSameAs(innerInvoker);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void isolatesNestedRpcInvocationsAndRestoresRegistry(boolean innerThrows) {
    RpcException failure = new RpcException("expected");
    String innerRegistry = "zookeeper://localhost:2182";
    NoopInvoker direct = new NoopInvoker(DUMMY_URL);
    NoopInvoker innerDelegate =
        new NoopInvoker(DUMMY_URL) {
          @Override
          public Result invoke(Invocation invocation) {
            // A single direct URL can go through the protocol filters without a Cluster.join.
            direct.invoke(new RpcInvocation());
            Result result = super.invoke(invocation);
            if (innerThrows) {
              throw failure;
            }
            return result;
          }
        };
    Invoker<Object> inner = RegistryCapturingInvoker.wrap(innerDelegate, innerRegistry);
    RpcInvocation innerInvocation = new RpcInvocation();
    NoopInvoker outer =
        new NoopInvoker(DUMMY_URL) {
          @Override
          public Result invoke(Invocation invocation) {
            if (innerThrows) {
              assertThatThrownBy(() -> inner.invoke(innerInvocation)).isSameAs(failure);
            } else {
              inner.invoke(innerInvocation);
            }
            return super.invoke(invocation);
          }
        };
    RpcInvocation outerInvocation = new RpcInvocation();

    RegistryCapturingInvoker.wrap(outer, REGISTRY_ADDRESS).invoke(outerInvocation);

    assertThat(direct.capturedRegistryAddress).isNull();
    assertThat(innerDelegate.capturedRegistryAddress).isEqualTo(innerRegistry);
    assertThat(outer.capturedRegistryAddress).isEqualTo(REGISTRY_ADDRESS);
    assertThat(DubboRegistryUtil.extractRegistryAddress(innerInvocation)).isNull();
    assertThat(DubboRegistryUtil.extractRegistryAddress(outerInvocation)).isNull();
  }

  @Test
  void keepsRegistryForDerivedInvocationThroughStaticDirectory() {
    NoopInvoker group = new NoopInvoker(DUMMY_URL);
    StaticDirectory<Object> directory = new StaticDirectory<>(singletonList(group));
    Invoker<Object> joined =
        new RegistryCapturingClusterWrapper(new FakeCluster(group)).join(directory);
    NoopInvoker outer =
        new NoopInvoker(DUMMY_URL) {
          @Override
          public Result invoke(Invocation invocation) {
            // MergeableClusterInvoker can send a copy of the same RPC through a group directory.
            return joined.invoke(new RpcInvocation(invocation, joined));
          }
        };
    RpcInvocation invocation = new RpcInvocation();
    invocation.setMethodName("echo");
    invocation.setAttachment("path", DUMMY_URL.getPath());

    RegistryCapturingInvoker.wrap(outer, REGISTRY_ADDRESS).invoke(invocation);

    assertThat(group.capturedRegistryAddress).isEqualTo(REGISTRY_ADDRESS);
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
