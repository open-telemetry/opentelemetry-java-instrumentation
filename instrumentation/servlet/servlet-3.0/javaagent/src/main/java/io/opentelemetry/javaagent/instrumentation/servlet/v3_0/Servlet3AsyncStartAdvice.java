/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v3_0;

import static io.opentelemetry.javaagent.instrumentation.servlet.v3_0.Servlet3Singletons.helper;

import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import javax.annotation.Nullable;
import javax.servlet.AsyncContext;
import javax.servlet.ServletRequest;
import javax.servlet.http.HttpServletRequest;
import net.bytebuddy.asm.Advice;

@SuppressWarnings("unused")
public class Servlet3AsyncStartAdvice {

  @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
  public static CallDepth startAsyncEnter() {
    CallDepth callDepth = CallDepth.forClass(AsyncContext.class);
    // This allows to detect the outermost invocation of startAsync in method exit
    callDepth.getAndIncrement();
    return callDepth;
  }

  @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
  public static void startAsyncExit(
      @Advice.This ServletRequest servletRequest,
      @Advice.Enter CallDepth callDepth,
      @Advice.Thrown @Nullable Throwable throwable) {

    if (callDepth.decrementAndGet() != 0 || throwable != null) {
      // Only attach a listener after a successful outermost invocation.
      return;
    }

    if (throwable == null && servletRequest instanceof HttpServletRequest) {
      HttpServletRequest request = (HttpServletRequest) servletRequest;

      helper().attachAsyncListener(request, Context.current());
    }
  }
}
