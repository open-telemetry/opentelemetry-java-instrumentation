/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.azurecore.v1_53;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.instrumentation.azurecore.v1_53.SuppressNestedClientHelper.disallowNestedClientSpanMono;
import static io.opentelemetry.javaagent.instrumentation.azurecore.v1_53.SuppressNestedClientHelper.getNestedClientSuppressionContext;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import com.azure.core.http.HttpResponse;
import com.azure.core.util.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import reactor.core.publisher.Mono;

class AzureHttpClientInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("com.azure.core.http.HttpClient");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("com.azure.core.http.HttpClient"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isPublic()
            .and(named("send"))
            .and(takesArgument(1, named("com.azure.core.util.Context")))
            .and(returns(named("reactor.core.publisher.Mono"))),
        getClass().getName() + "$SuppressNestedClientMonoAdvice");
    transformer.applyAdviceToMethod(
        isPublic()
            .and(named("sendSync"))
            .and(takesArgument(1, named("com.azure.core.util.Context")))
            .and(returns(named("com.azure.core.http.HttpResponse"))),
        getClass().getName() + "$SuppressNestedClientSyncAdvice");
  }

  @SuppressWarnings("unused")
  public static class SuppressNestedClientMonoAdvice {
    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static Mono<HttpResponse> asyncSendExit(
        @Advice.Argument(1) Context azContext, @Advice.Return Mono<HttpResponse> mono) {
      return disallowNestedClientSpanMono(mono, azContext);
    }
  }

  @SuppressWarnings("unused")
  public static class SuppressNestedClientSyncAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Scope syncSendEnter(@Advice.Argument(1) Context azContext) {
      io.opentelemetry.context.Context context = getNestedClientSuppressionContext(azContext);
      return context != null ? context.makeCurrent() : null;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void syncSendExit(@Advice.Enter @Nullable Scope scope) {
      if (scope != null) {
        scope.close();
      }
    }
  }
}
