/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static net.bytebuddy.matcher.ElementMatchers.declaresMethod;
import static net.bytebuddy.matcher.ElementMatchers.is;
import static net.bytebuddy.matcher.ElementMatchers.isAbstract;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.isStatic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.not;
import static net.bytebuddy.matcher.ElementMatchers.returns;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.List;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.logging.log4j.core.ContextDataInjector;
import org.apache.logging.log4j.core.impl.ThreadContextDataInjector.ForGarbageFreeThreadContextMap;
import org.apache.logging.log4j.util.StringMap;

class ContextDataInjectorInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("org.apache.logging.log4j.core.ContextDataInjector");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    // An injector may inherit its implementation from a class without the interface.
    return declaresMethod(injectContextDataMethod());
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        injectContextDataMethod(), getClass().getName() + "$InjectContextDataAdvice");
  }

  private static ElementMatcher.Junction<MethodDescription> injectContextDataMethod() {
    return named("injectContextData")
        .and(isPublic())
        .and(not(isStatic()))
        .and(not(isAbstract()))
        .and(takesArguments(is(List.class), named("org.apache.logging.log4j.util.StringMap")))
        .and(returns(named("org.apache.logging.log4j.util.StringMap")));
  }

  @SuppressWarnings("unused")
  public static class InjectContextDataAdvice {
    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static StringMap onExit(
        @Advice.This Object injector,
        @Advice.Argument(1) StringMap reusable,
        @Advice.Return StringMap contextData) {
      if (!(injector instanceof ContextDataInjector)) {
        return contextData;
      }
      // Only the built-in garbage-free injector's reusable map is owned by this log event.
      // Other results may be shared with a context map, provider, or custom injector.
      boolean copy =
          !(injector instanceof ForGarbageFreeThreadContextMap)
              || contextData != reusable
              || contextData.isFrozen();
      return Log4j2Singletons.addContextData(contextData, copy);
    }
  }
}
