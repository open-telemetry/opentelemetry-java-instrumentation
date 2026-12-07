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
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.asm.Advice.AssignReturned.ToArguments.ToArgument;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

/**
 * Wraps the supplier returned by {@code CircuitBreaker.decorateCheckedSupplier} so that each call
 * through it is reported as a span. {@code executeCheckedSupplier}, which the Spring
 * {@code @CircuitBreaker} aspect uses, delegates to this decorator.
 *
 * <p>The supplied protected call is also wrapped so that the span can tell whether the decorated
 * call reached it. A call that throws {@code CallNotPermittedException} before entering the
 * protected call was not permitted by this circuit breaker.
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

    @AssignReturned.ToArguments(@ToArgument(1))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static <T> ProtectedCall<T> onEnter(@Advice.Argument(1) CheckedSupplier<T> supplier) {
      return ProtectedCall.wrap(supplier);
    }

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static <T> CheckedSupplier<T> onExit(
        @Advice.Argument(0) CircuitBreaker circuitBreaker,
        @Advice.Enter @Nullable ProtectedCall<T> protectedCall,
        @Advice.Return CheckedSupplier<T> decorated) {
      if (protectedCall == null) {
        // The protected call was not wrapped, so a rejection could not be told from a failure.
        return decorated;
      }
      return TracingCheckedSupplier.wrap(circuitBreaker, protectedCall, decorated);
    }
  }
}
