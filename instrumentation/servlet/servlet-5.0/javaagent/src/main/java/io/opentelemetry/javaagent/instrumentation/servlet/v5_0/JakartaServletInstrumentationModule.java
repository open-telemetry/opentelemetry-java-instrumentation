/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.v5_0;

import static java.util.Arrays.asList;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.async.AsyncContextInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.async.AsyncContextStartInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.async.AsyncStartInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.response.HttpServletResponseInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.response.JettyContentLengthInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.response.TomcatResponseFacadeInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.service.RequestDispatcherForwardInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.service.ServletAndFilterInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.service.ServletOutputStreamInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.service.ServletResponseResetInstrumentation;
import java.util.List;

@AutoService(InstrumentationModule.class)
public class JakartaServletInstrumentationModule extends InstrumentationModule {
  private static final String BASE_PACKAGE = "jakarta.servlet";

  public JakartaServletInstrumentationModule() {
    super("servlet-5.0", "servlet");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return asList(
        new AsyncContextInstrumentation(
            BASE_PACKAGE, adviceClassName(".async.AsyncDispatchAdvice")),
        new AsyncContextStartInstrumentation(
            BASE_PACKAGE, adviceClassName(".async.AsyncContextStartAdvice")),
        new AsyncStartInstrumentation(BASE_PACKAGE, adviceClassName(".async.AsyncStartAdvice")),
        new ServletAndFilterInstrumentation(
            BASE_PACKAGE,
            adviceClassName(".service.JakartaServletServiceAdvice"),
            adviceClassName(".service.JakartaServletInitAdvice"),
            adviceClassName(".service.JakartaServletFilterInitAdvice")),
        new ServletOutputStreamInstrumentation(
            BASE_PACKAGE,
            adviceClassName(".Servlet5OutputStreamWriteBytesAndOffsetAdvice"),
            adviceClassName(".Servlet5OutputStreamWriteBytesAdvice"),
            adviceClassName(".Servlet5OutputStreamWriteIntAdvice")),
        new ServletResponseResetInstrumentation(
            BASE_PACKAGE, adviceClassName(".Servlet5ResponseResetAdvice")),
        new JettyContentLengthInstrumentation(
            adviceClassName(".Servlet5JettyContentLengthAdvice"),
            "jakarta.servlet.ServletResponse"),
        new RequestDispatcherForwardInstrumentation(
            BASE_PACKAGE, adviceClassName(".Servlet5RequestDispatcherForwardAdvice")),
        new HttpServletResponseInstrumentation(
            BASE_PACKAGE, adviceClassName(".response.ResponseSendAdvice")),
        new TomcatResponseFacadeInstrumentation(
            BASE_PACKAGE, adviceClassName(".Servlet5TomcatResponseContentLengthAdvice")));
  }

  private static String adviceClassName(String suffix) {
    return JakartaServletInstrumentationModule.class.getPackage().getName() + suffix;
  }
}
