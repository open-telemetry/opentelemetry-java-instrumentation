/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vaadin.v14_2;

import static net.bytebuddy.matcher.ElementMatchers.declaresField;
import static net.bytebuddy.matcher.ElementMatchers.fieldType;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.Map;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class ConfiguredRoutesInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("com.vaadin.flow.router.internal.ConfiguredRoutes")
        .and(declaresField(named("routeMap").and(fieldType(Map.class))));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("getNavigationRouteTarget")
            .and(takesArguments(String.class))
            .and(returns(named(VaadinRoute.NAVIGATION_ROUTE_TARGET))),
        getClass().getName() + "$ResolveAdvice");
  }

  @SuppressWarnings("unused")
  public static class ResolveAdvice {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Return @Nullable Object match, @Advice.FieldValue("routeMap") Map<String, ?> routes)
        throws Throwable {
      if (match != null) {
        VaadinRoute.recoverTemplate(match, routes);
      }
    }
  }
}
