/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.resilience4j.circuitbreaker.v2_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static net.bytebuddy.matcher.ElementMatchers.isStatic;
import static net.bytebuddy.matcher.ElementMatchers.named;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.core.functions.CheckedSupplier;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

/**
 * Wraps the supplier returned by {@code CircuitBreaker.decorateCheckedSupplier} so that each call
 * through it is reported as a span. {@code executeCheckedSupplier}, which the Spring
 * {@code @CircuitBreaker} aspect uses, delegates to this decorator.
 */
class CircuitBreakerInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("io.github.resilience4j.circuitbreaker.CircuitBreaker");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isStatic()
            .and(named("decorateCheckedSupplier"))
            .and(
                takesArguments(
                    named("io.github.resilience4j.circuitbreaker.CircuitBreaker"),
                    named("io.github.resilience4j.core.functions.CheckedSupplier"))),
        getClass().getName() + "$DecorateCheckedSupplierAdvice");
  }

  @SuppressWarnings("unused")
  public static class DecorateCheckedSupplierAdvice {

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static <T> CheckedSupplier<T> onExit(
        @Advice.Argument(0) CircuitBreaker circuitBreaker,
        @Advice.Return CheckedSupplier<T> decorated) {
      return TracingCheckedSupplier.wrap(circuitBreaker, decorated);
    }
  }
}
