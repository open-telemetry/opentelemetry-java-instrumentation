/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.wicket.v8_0;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.wicket.request.IRequestHandler;

class ResourceMapperInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.apache.wicket.core.request.mapper.ResourceMapper");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("mapRequest").and(takesArgument(0, named("org.apache.wicket.request.Request"))),
        getClass().getName() + "$MapRequestAdvice");
  }

  @SuppressWarnings("unused")
  public static class MapRequestAdvice {

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Return @Nullable IRequestHandler handler,
        @Advice.FieldValue("mountSegments") String[] mountSegments) {
      if (handler != null) {
        WicketServerSpanNaming.setMount(handler, mountSegments);
      }
    }
  }
}
