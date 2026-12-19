/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.hbase.client.v1_4;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.getRequestAndContext;
import static io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.resetRequestAndContext;
import static io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientState.setRequestAndContext;
import static io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseClientUtil.createRequest;
import static io.opentelemetry.javaagent.instrumentation.hbase.client.v1_4.HbaseSingletons.instrumenter;
import static net.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseRequest;
import io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.HbaseServerTarget;
import io.opentelemetry.javaagent.instrumentation.hbase.client.common.v1_0.RequestAndContext;
import java.net.InetSocketAddress;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.hbase.ipc.AbstractRpcClient;

class AbstractRpcClientInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.apache.hadoop.hbase.ipc.AbstractRpcClient");
  }

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("com.google.protobuf.Descriptors")
        .or(hasClassesNamed("org.apache.hadoop.hbase.shaded.com.google.protobuf.Descriptors"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isConstructor().and(takesArgument(0, named("org.apache.hadoop.conf.Configuration"))),
        getClass().getName() + "$ConstructorAdvice");

    transformer.applyAdviceToMethod(
        named("callMethod")
            .and(
                takesArgument(
                    0,
                    namedOneOf(
                        "com.google.protobuf.Descriptors$MethodDescriptor",
                        "org.apache.hadoop.hbase.shaded.com.google.protobuf.Descriptors$MethodDescriptor")))
            .and(takesArgument(4, named("org.apache.hadoop.hbase.security.User")))
            .and(takesArgument(5, InetSocketAddress.class)),
        getClass().getName() + "$CallMethodAdvice");
  }

  @SuppressWarnings("unused")
  public static class ConstructorAdvice {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This AbstractRpcClient<?> client, @Advice.Argument(0) Configuration configuration) {
      HbaseServerTarget.store(client, configuration);
    }
  }

  @SuppressWarnings("unused")
  public static class CallMethodAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.This AbstractRpcClient<?> client,
        @Advice.Argument(0) Object md,
        @Advice.Argument(2) Object param) {
      HbaseRequest request = createRequest(md, param, HbaseServerTarget.get(client));
      Context parentContext = Context.current();
      RequestAndContext previous = getRequestAndContext();
      if (!instrumenter().shouldStart(parentContext, request)) {
        if (previous == null) {
          return null;
        }
        // An inline failure callback can start a suppressed RPC whose Call must not pick up
        // the enclosing request.
        AdviceScope adviceScope = new AdviceScope(null, previous);
        resetRequestAndContext();
        return adviceScope;
      }
      Context context = instrumenter().start(parentContext, request);
      Scope scope = context.makeCurrent();
      RequestAndContext requestAndContext = RequestAndContext.create(request, scope, context);
      AdviceScope adviceScope = new AdviceScope(requestAndContext, previous);
      setRequestAndContext(requestAndContext);
      return adviceScope;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      if (adviceScope == null) {
        return;
      }

      if (adviceScope.previous == null) {
        resetRequestAndContext();
      } else {
        setRequestAndContext(adviceScope.previous);
      }
      RequestAndContext requestAndContext = adviceScope.requestAndContext;
      if (requestAndContext == null) {
        return;
      }
      requestAndContext.getScope().close();

      if (throwable != null) {
        instrumenter()
            .end(requestAndContext.getContext(), requestAndContext.getRequest(), null, throwable);
      }
    }

    public static class AdviceScope {
      @Nullable private final RequestAndContext requestAndContext;
      @Nullable private final RequestAndContext previous;

      private AdviceScope(
          @Nullable RequestAndContext requestAndContext, @Nullable RequestAndContext previous) {
        this.requestAndContext = requestAndContext;
        this.previous = previous;
      }
    }
  }
}
