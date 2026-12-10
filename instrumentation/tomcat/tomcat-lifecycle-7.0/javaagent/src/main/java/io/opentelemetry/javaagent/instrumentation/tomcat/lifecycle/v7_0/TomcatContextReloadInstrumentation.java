/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import static io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0.TomcatLifecycleSingletons.contextReloadInstrumenter;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesNoArguments;

import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.catalina.Context;

/**
 * Instruments {@code StandardContext#reload()}, which stops and starts a web application without
 * removing it from its host. The stop and the start are part of the reload, they are not reported
 * as an undeploy and a deploy.
 */
public class TomcatContextReloadInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.apache.catalina.core.StandardContext");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isPublic().and(named("reload")).and(takesNoArguments()),
        getClass().getName() + "$ReloadAdvice");
  }

  @SuppressWarnings("unused")
  public static class ReloadAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static TomcatContainerInstrumentation.AdviceScope onEnter(@Advice.This Context context) {
      // Tomcat refuses to reload a context that is not started
      if (!context.getState().isAvailable()) {
        return null;
      }
      return TomcatContainerInstrumentation.AdviceScope.start(
          contextReloadInstrumenter(), context, CallDepth.forClass(ReloadAdvice.class));
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable TomcatContainerInstrumentation.AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(throwable);
      }
    }
  }
}
