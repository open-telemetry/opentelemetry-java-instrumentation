/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.nacosclient.v2_0;

import static io.opentelemetry.instrumentation.api.incubator.semconv.rpc.internal.RpcExceptionEventExtractors.setRpcClientExceptionEventExtractor;
import static io.opentelemetry.instrumentation.api.incubator.semconv.rpc.internal.RpcExceptionEventExtractors.setRpcServerExceptionEventExtractor;

import com.alibaba.nacos.api.remote.request.Request;
import com.alibaba.nacos.api.remote.response.Response;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapSetter;
import io.opentelemetry.instrumentation.api.incubator.config.internal.DeclarativeConfigUtil;
import io.opentelemetry.instrumentation.api.incubator.semconv.rpc.RpcClientAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.rpc.RpcServerAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.rpc.RpcSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.rpc.internal.RpcSchemaUrls;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.instrumentation.api.semconv.network.NetworkAttributesExtractor;
import io.opentelemetry.instrumentation.api.semconv.network.ServerAttributesExtractor;
import javax.annotation.Nullable;

public class NacosClientSingletons {
  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.nacos-client-2.0";
  private static final boolean CAPTURE_EXPERIMENTAL_SPAN_ATTRIBUTES =
      DeclarativeConfigUtil.getInstrumentationConfig(GlobalOpenTelemetry.get(), "nacos_client")
          .getBoolean("experimental_span_attributes/development", false);

  private static final Instrumenter<NacosClientRequest, Response> clientInstrumenter =
      createClientInstrumenter();
  private static final Instrumenter<NacosClientRequest, Response> serverInstrumenter =
      createServerInstrumenter();

  // GrpcClient.serverCheck builds the request it sends on the calling thread
  private static final ThreadLocal<Context> serverCheckContext = new ThreadLocal<>();
  private static final TextMapSetter<Request> REQUEST_HEADER_SETTER =
      (carrier, key, value) -> {
        if (carrier != null) {
          carrier.putHeader(key, value);
        }
      };

  private NacosClientSingletons() {}

  public static ContextAndScope startClientSpan(NacosClientRequest request) {
    Context parentContext = Context.current();
    if (!clientInstrumenter.shouldStart(parentContext, request)) {
      return null;
    }
    Context context = clientInstrumenter.start(parentContext, request);
    return new ContextAndScope(context, context.makeCurrent());
  }

  @Nullable
  public static ContextAndScope startServerCheckSpan(NacosClientRequest request) {
    ContextAndScope contextAndScope = startClientSpan(request);
    if (contextAndScope != null) {
      serverCheckContext.set(contextAndScope.getContext());
    }
    return contextAndScope;
  }

  public static void endServerCheckSpan(
      @Nullable ContextAndScope contextAndScope,
      NacosClientRequest request,
      @Nullable Response response,
      @Nullable Throwable error) {
    if (contextAndScope == null) {
      return;
    }
    serverCheckContext.remove();
    endClientSpan(contextAndScope, request, response, error);
  }

  /** Injects the server check span context into the request Nacos actually sends. */
  public static void injectIntoServerCheckRequest(Request request) {
    Context context = serverCheckContext.get();
    if (context == null) {
      return;
    }
    GlobalOpenTelemetry.get()
        .getPropagators()
        .getTextMapPropagator()
        .inject(context, request, REQUEST_HEADER_SETTER);
  }

  public static void endClientSpan(
      @Nullable ContextAndScope contextAndScope,
      NacosClientRequest request,
      @Nullable Response response,
      @Nullable Throwable error) {
    if (contextAndScope == null) {
      return;
    }
    contextAndScope.closeScope();
    clientInstrumenter.end(contextAndScope.getContext(), request, response, error);
  }

  public static ContextAndScope startServerSpan(NacosClientRequest request) {
    Context parentContext = Context.current();
    if (!serverInstrumenter.shouldStart(parentContext, request)) {
      return null;
    }
    Context context = serverInstrumenter.start(parentContext, request);
    return new ContextAndScope(context, context.makeCurrent());
  }

  public static void endServerSpan(
      @Nullable ContextAndScope contextAndScope,
      NacosClientRequest request,
      @Nullable Response response,
      @Nullable Throwable error) {
    if (contextAndScope == null) {
      return;
    }
    contextAndScope.closeScope();
    serverInstrumenter.end(contextAndScope.getContext(), request, response, error);
  }

  private static Instrumenter<NacosClientRequest, Response> createClientInstrumenter() {
    NacosClientRpcAttributesGetter rpcAttributesGetter = new NacosClientRpcAttributesGetter();
    NacosClientNetworkAttributesGetter networkAttributesGetter =
        new NacosClientNetworkAttributesGetter();
    InstrumenterBuilder<NacosClientRequest, Response> builder =
        Instrumenter.<NacosClientRequest, Response>builder(
                GlobalOpenTelemetry.get(),
                INSTRUMENTATION_NAME,
                RpcSpanNameExtractor.create(rpcAttributesGetter))
            .setSchemaUrl(RpcSchemaUrls.SCHEMA_URL)
            .addAttributesExtractor(RpcClientAttributesExtractor.create(rpcAttributesGetter))
            .addAttributesExtractor(ServerAttributesExtractor.create(networkAttributesGetter))
            .addAttributesExtractor(NetworkAttributesExtractor.create(networkAttributesGetter))
            .setSpanStatusExtractor(new NacosClientSpanStatusExtractor());
    if (CAPTURE_EXPERIMENTAL_SPAN_ATTRIBUTES) {
      builder.addAttributesExtractor(new NacosClientAttributesExtractor());
    }
    setRpcClientExceptionEventExtractor(builder);
    return builder.buildClientInstrumenter(NacosRequestHeaderSetter.INSTANCE);
  }

  private static Instrumenter<NacosClientRequest, Response> createServerInstrumenter() {
    NacosClientRpcAttributesGetter rpcAttributesGetter = new NacosClientRpcAttributesGetter();
    NacosClientNetworkAttributesGetter networkAttributesGetter =
        new NacosClientNetworkAttributesGetter();
    InstrumenterBuilder<NacosClientRequest, Response> builder =
        Instrumenter.<NacosClientRequest, Response>builder(
                GlobalOpenTelemetry.get(),
                INSTRUMENTATION_NAME,
                RpcSpanNameExtractor.create(rpcAttributesGetter))
            .setSchemaUrl(RpcSchemaUrls.SCHEMA_URL)
            .addAttributesExtractor(RpcServerAttributesExtractor.create(rpcAttributesGetter))
            .addAttributesExtractor(ServerAttributesExtractor.create(networkAttributesGetter))
            .addAttributesExtractor(NetworkAttributesExtractor.create(networkAttributesGetter))
            .setSpanStatusExtractor(new NacosClientSpanStatusExtractor());
    if (CAPTURE_EXPERIMENTAL_SPAN_ATTRIBUTES) {
      builder.addAttributesExtractor(new NacosClientAttributesExtractor());
    }
    setRpcServerExceptionEventExtractor(builder);
    return builder.buildServerInstrumenter(NacosRequestHeaderGetter.INSTANCE);
  }
}
