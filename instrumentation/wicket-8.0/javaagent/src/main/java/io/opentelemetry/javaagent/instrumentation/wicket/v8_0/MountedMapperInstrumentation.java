/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.wicket.v8_0;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.wicket.core.request.mapper.AbstractBookmarkableMapper;
import org.apache.wicket.core.request.mapper.MountedMapper;
import org.apache.wicket.request.IRequestHandler;

class MountedMapperInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    // MountedMapper inherits both methods.
    return named("org.apache.wicket.core.request.mapper.AbstractBookmarkableMapper");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("mapRequest").and(takesArgument(0, named("org.apache.wicket.request.Request"))),
        getClass().getName() + "$MapRequestAdvice");
    transformer.applyAdviceToMethod(
        named("urlStartsWithMountedSegments")
            .and(takesArgument(0, named("org.apache.wicket.request.Url"))),
        getClass().getName() + "$MatchAdvice");
  }

  // MountedMapper can return a handler for a home-page redirect without matching its mount.
  public static class MountMatch {
    private static final ScopedThreadValue<MountMatch> CURRENT = new ScopedThreadValue<>();

    final MountedMapper mapper;
    boolean matched;

    MountMatch(MountedMapper mapper) {
      this.mapper = mapper;
    }
  }

  @SuppressWarnings("unused")
  public static class MapRequestAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    @Nullable
    public static MountMatch onEnter(@Advice.This AbstractBookmarkableMapper mapper) {
      return MountMatch.CURRENT.set(
          mapper instanceof MountedMapper ? new MountMatch((MountedMapper) mapper) : null);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable MountMatch previous,
        @Advice.Return @Nullable IRequestHandler handler,
        @Advice.FieldValue("mountSegments") String[] mountSegments) {
      MountMatch match = MountMatch.CURRENT.get();
      MountMatch.CURRENT.restore(previous);
      if (match != null && match.matched && handler != null) {
        WicketServerSpanNaming.setMount(handler, mountSegments);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class MatchAdvice {

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This AbstractBookmarkableMapper mapper, @Advice.Return boolean matched) {
      if (matched) {
        MountMatch match = MountMatch.CURRENT.get();
        if (match != null && match.mapper == mapper) {
          match.matched = true;
        }
      }
    }
  }
}
