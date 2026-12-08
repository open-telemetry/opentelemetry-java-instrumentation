/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.nacosclient.v2_0;

import static net.bytebuddy.matcher.ElementMatchers.isMethod;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import com.alibaba.nacos.api.grpc.auto.RequestGrpc;
import com.alibaba.nacos.api.remote.response.Response;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class GrpcClientInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("com.alibaba.nacos.common.remote.client.grpc.GrpcClient");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isMethod()
            .and(named("serverCheck"))
            .and(takesArguments(3))
            .and(takesArgument(0, String.class))
            .and(takesArgument(1, int.class))
            .and(
                takesArgument(
                    2, named("com.alibaba.nacos.api.grpc.auto.RequestGrpc$RequestFutureStub"))),
        getClass().getName() + "$ServerCheckAdvice");
    // before 2.0.2 the server address is not passed to serverCheck
    transformer.applyAdviceToMethod(
        isMethod()
            .and(named("serverCheck"))
            .and(takesArguments(1))
            .and(
                takesArgument(
                    0, named("com.alibaba.nacos.api.grpc.auto.RequestGrpc$RequestFutureStub"))),
        getClass().getName() + "$StubServerCheckAdvice");
  }

  @SuppressWarnings("unused")
  public static class ServerCheckAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static State onEnter(
        @Advice.Argument(0) String serverIp, @Advice.Argument(1) int serverPort) {
      return State.start(NacosRequestMapper.createServerCheckRequest(serverIp, serverPort));
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable State state,
        @Advice.Return @Nullable Response response,
        @Advice.Thrown @Nullable Throwable throwable) {
      if (state != null) {
        state.end(response, throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class StubServerCheckAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static State onEnter(@Advice.Argument(0) RequestGrpc.RequestFutureStub requestStub) {
      return State.start(
          NacosRequestMapper.createServerCheckRequest(requestStub.getChannel().authority()));
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable State state,
        @Advice.Return @Nullable Response response,
        @Advice.Thrown @Nullable Throwable throwable) {
      if (state != null) {
        state.end(response, throwable);
      }
    }
  }

  public static class State {
    private final NacosClientRequest request;
    private final ContextAndScope contextAndScope;

    private State(NacosClientRequest request, ContextAndScope contextAndScope) {
      this.request = request;
      this.contextAndScope = contextAndScope;
    }

    @Nullable
    public static State start(NacosClientRequest request) {
      ContextAndScope contextAndScope = NacosClientSingletons.startServerCheckSpan(request);
      return contextAndScope == null ? null : new State(request, contextAndScope);
    }

    public void end(@Nullable Response response, @Nullable Throwable throwable) {
      NacosClientSingletons.endServerCheckSpan(contextAndScope, request, response, throwable);
    }
  }
}
