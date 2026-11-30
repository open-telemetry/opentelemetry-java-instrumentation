/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0.async;

import static io.opentelemetry.javaagent.instrumentation.servlet.v5_0.Servlet5Singletons.helper;

import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.http.HttpServletRequest;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.implementation.bytecode.assign.Assigner;

public class AsyncStartAdvice {

  @SuppressWarnings("unused")
  public static class MethodAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static CallDepth startAsyncEnter() {
      // This allows to detect the outermost invocation of startAsync in method exit
      CallDepth callDepth = CallDepth.forClass(AsyncContext.class);
      callDepth.getAndIncrement();
      return callDepth;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void startAsyncExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.This(typing = Assigner.Typing.DYNAMIC) HttpServletRequest request,
        @Advice.Enter CallDepth callDepth) {

      if (callDepth.decrementAndGet() != 0) {
        // This is not the outermost invocation, ignore.
        return;
      }

      if (throwable == null && request != null) {
        helper().attachAsyncListener(request, Context.current());
      }
    }
  }
}
