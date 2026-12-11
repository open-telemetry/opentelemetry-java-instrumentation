/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.okhttp.v3_0;

import static io.opentelemetry.javaagent.instrumentation.okhttp.v3_0.OkHttp3Singletons.connectionErrorInterceptor;
import static io.opentelemetry.javaagent.instrumentation.okhttp.v3_0.OkHttp3Singletons.contextInterceptor;
import static io.opentelemetry.javaagent.instrumentation.okhttp.v3_0.OkHttp3Singletons.tracingInterceptor;
import static io.opentelemetry.javaagent.instrumentation.okhttp.v3_0.OkHttp3Singletons.transportInterceptor;
import static net.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.bytebuddy.matcher.ElementMatchers.named;

import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.List;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;

class OkHttp3Instrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("okhttp3.OkHttpClient$Builder");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(isConstructor(), getClass().getName() + "$ConstructorAdvice");
    transformer.applyAdviceToMethod(named("build"), getClass().getName() + "$BuildAdvice");
  }

  @SuppressWarnings("unused")
  public static class BuildAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static void onEnter(@Advice.This OkHttpClient.Builder builder) {
      // Application interceptors added to the builder must run before transport scoping.
      List<Interceptor> interceptors = builder.networkInterceptors();
      if (interceptors.remove(transportInterceptor())
          && interceptors.contains(tracingInterceptor())) {
        builder.addNetworkInterceptor(transportInterceptor());
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ConstructorAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static CallDepth trackCallDepth() {
      CallDepth callDepth = CallDepth.forClass(OkHttpClient.Builder.class);
      callDepth.getAndIncrement();
      return callDepth;
    }

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void addTracingInterceptor(
        @Advice.This OkHttpClient.Builder builder, @Advice.Enter @Nullable CallDepth callDepth) {
      // No-args constructor is automatically called by constructors with args, but we only want to
      // run once from the constructor with args because that is where the dedupe needs to happen.
      if (callDepth == null || callDepth.decrementAndGet() > 0) {
        return;
      }
      if (!builder.interceptors().contains(contextInterceptor())) {
        builder.interceptors().add(0, contextInterceptor());
        builder.interceptors().add(1, connectionErrorInterceptor());
      }
      if (!builder.networkInterceptors().contains(tracingInterceptor())) {
        builder.addNetworkInterceptor(tracingInterceptor());
        builder.addNetworkInterceptor(transportInterceptor());
      }
    }
  }
}
