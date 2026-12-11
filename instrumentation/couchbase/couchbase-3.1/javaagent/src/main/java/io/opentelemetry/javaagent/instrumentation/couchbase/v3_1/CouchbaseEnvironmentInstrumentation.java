/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.couchbase.v3_1;

import static net.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.bytebuddy.matcher.ElementMatchers.named;

import com.couchbase.client.core.cnc.RequestTracer;
import com.couchbase.client.core.env.CoreEnvironment;
import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class CouchbaseEnvironmentInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("com.couchbase.client.core.env.CoreEnvironment$Builder");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(isConstructor(), getClass().getName() + "$ConstructorAdvice");
  }

  @SuppressWarnings("unused")
  public static class ConstructorAdvice {

    private static final RequestTracer requestTracer =
        CouchbaseRequestTracer.create(GlobalOpenTelemetry.get(), false);
    private static final RequestTracer legacyRequestTracer =
        CouchbaseRequestTracer.create(GlobalOpenTelemetry.get(), true);

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.This CoreEnvironment.Builder<?> builder) {
      boolean legacyBridge = isLegacyBridge(builder.getClass().getClassLoader());
      builder.requestTracer(legacyBridge ? legacyRequestTracer : requestTracer);
    }

    @SuppressWarnings("EffectivelyPrivate")
    public static boolean isLegacyBridge(ClassLoader classLoader) {
      try {
        Class.forName("com.couchbase.client.core.endpoint.EventingEndpoint", false, classLoader);
        return false;
      } catch (ClassNotFoundException ignored) {
        return true;
      }
    }
  }
}
