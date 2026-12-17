/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vaadin.v14_2;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static net.bytebuddy.matcher.ElementMatchers.named;

import com.vaadin.flow.router.NavigationEvent;
import com.vaadin.flow.router.NavigationTrigger;
import com.vaadin.flow.router.internal.AbstractNavigationStateRenderer;
import com.vaadin.flow.router.internal.NavigationStateRenderer;
import com.vaadin.flow.server.VaadinRequest;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class NavigationStateRendererInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("com.vaadin.flow.router.internal.AbstractNavigationStateRenderer");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("handle").and(takesArguments(named("com.vaadin.flow.router.NavigationEvent"))),
        getClass().getName() + "$HandleAdvice");
  }

  @SuppressWarnings("unused")
  public static class HandleAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static void onEnter(
        @Advice.This AbstractNavigationStateRenderer renderer,
        @Advice.Argument(0) NavigationEvent event)
        throws Throwable {
      if (!(renderer instanceof NavigationStateRenderer)
          || event.getTrigger() != NavigationTrigger.PAGE_LOAD) {
        return;
      }
      // Client-side bootstrapping can also trigger PAGE_LOAD on a UI event POST.
      VaadinRequest request = VaadinRequest.getCurrent();
      if (request == null) {
        return;
      }
      String method = request.getMethod();
      if ("GET".equals(method) || "HEAD".equals(method)) {
        VaadinRoute.update(renderer.getNavigationState());
      }
    }
  }
}
