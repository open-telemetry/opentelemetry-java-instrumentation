/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.boot.actuator.autoconfigure.v2_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesNoArguments;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.composite.CompositeMeterRegistry;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.micrometer.v1_5.MicrometerSingletons;
import java.util.Set;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class CompositeMeterRegistryInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("io.micrometer.core.instrument.composite.CompositeMeterRegistry");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("getRegistries").and(takesNoArguments()),
        getClass().getName() + "$GetRegistriesAdvice");
    transformer.applyAdviceToMethod(
        named("remove").and(takesArguments(named("io.micrometer.core.instrument.MeterRegistry"))),
        getClass().getName() + "$RemoveAdvice");
  }

  @SuppressWarnings("unused")
  public static class GetRegistriesAdvice {

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static Set<MeterRegistry> onExit(@Advice.Return Set<MeterRegistry> registries) {
      return MicrometerSingletons.sortOtelMeterRegistryLast(registries);
    }
  }

  @SuppressWarnings("unused")
  public static class RemoveAdvice {

    @Advice.OnMethodEnter(
        skipOn = Advice.OnNonDefaultValue.class,
        suppress = Throwable.class,
        inline = false)
    public static boolean onEnter(
        @Advice.This CompositeMeterRegistry composite, @Advice.Argument(0) MeterRegistry registry) {
      // Spring can remove the agent's registry from Metrics.globalRegistry on context
      // shutdown because we expose it as a bean. Keep it attached for other contexts.
      return registry == MicrometerSingletons.meterRegistry()
          && composite == Metrics.globalRegistry;
    }

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static CompositeMeterRegistry onExit(
        @Advice.This CompositeMeterRegistry composite,
        @Advice.Enter boolean skipped,
        @Advice.Return CompositeMeterRegistry result) {
      return skipped ? composite : result;
    }
  }
}
