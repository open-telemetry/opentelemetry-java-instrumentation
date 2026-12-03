/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.boot.actuator.autoconfigure.v2_0;

import static io.opentelemetry.javaagent.instrumentation.micrometer.v1_5.MicrometerSingletons.meterRegistry;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.micrometer.v1_5.SpringMeterRegistry;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.asm.Advice.AssignReturned.ToArguments.ToArgument;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class MeterRegistryPostProcessorInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return namedOneOf(
        "org.springframework.boot.actuate.autoconfigure.metrics.MeterRegistryConfigurer",
        "org.springframework.boot.actuate.autoconfigure.metrics.MeterRegistryPostProcessor",
        "org.springframework.boot.micrometer.metrics.autoconfigure.MeterRegistryPostProcessor");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        namedOneOf("configure", "applyCustomizers", "applyFilters", "applyBinders", "isBindable")
            .and(takesArgument(0, named("io.micrometer.core.instrument.MeterRegistry"))),
        getClass().getName() + "$PostProcessAdvice");
  }

  @SuppressWarnings("unused")
  public static class PostProcessAdvice {

    @AssignReturned.ToArguments(@ToArgument(0))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static MeterRegistry onEnter(@Advice.Argument(0) MeterRegistry registry) {
      // Configure the leaf, not the wrapper: Micrometer flattens nested composites and Boot 2.0
      // skips configuring composites altogether. Leave bean ownership and, in newer Boot versions,
      // global registration and shutdown tracking on the wrapper.
      return registry instanceof SpringMeterRegistry ? meterRegistry() : registry;
    }
  }
}
