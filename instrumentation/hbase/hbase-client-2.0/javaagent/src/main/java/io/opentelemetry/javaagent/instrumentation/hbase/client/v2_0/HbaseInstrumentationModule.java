/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.hbase.client.v2_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static java.util.Arrays.asList;
import static java.util.Collections.unmodifiableList;
import static net.bytebuddy.matcher.ElementMatchers.not;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import java.util.List;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public final class HbaseInstrumentationModule extends InstrumentationModule {

  private static final String CALL_UTIL = "org.apache.hadoop.hbase.ipc.OpenTelemetryCallUtil";

  public HbaseInstrumentationModule() {
    super("hbase-client-2.0", "hbase-client");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    return hasClassesNamed(
            // added in 2.0.0
            "org.apache.hadoop.hbase.ipc.RpcConnection",
            // added in 2.0.0
            "org.apache.hadoop.hbase.client.AsyncAdmin")
        // added in 2.5.0 (native OTel support)
        .and(not(hasClassesNamed("org.apache.hadoop.hbase.client.trace.IpcClientSpanBuilder")));
  }

  @Override
  public boolean isHelperClass(String className) {
    return CALL_UTIL.equals(className);
  }

  @Override
  public List<String> injectedClassNames() {
    return unmodifiableList(asList(CALL_UTIL));
  }

  @Override
  public List<String> exposedClassNames() {
    // OpenTelemetryCallUtil must share HBase's class loader to access package-private Call.
    // Expose these types so it uses the same state classes as the isolated advice.
    return unmodifiableList(
        asList(
            "io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.RequestAndContext",
            "io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseRequest"));
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return unmodifiableList(
        asList(
            new RegionServerCallableInstrumentation(),
            new AbstractRpcClientInstrumentation(),
            new RpcConnectionInstrumentation(),
            new NettyRpcDuplexHandlerInstrumentation(),
            new IpcCallInstrumentation()));
  }
}
