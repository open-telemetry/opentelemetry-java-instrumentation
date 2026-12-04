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
import io.opentelemetry.javaagent.instrumentation.servlet.common.response.SnippetResponseBodyInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.response.SnippetResponseBodyInstrumentation.Container;
import io.opentelemetry.javaagent.instrumentation.servlet.common.service.ServletAndFilterInstrumentation;
import io.opentelemetry.javaagent.instrumentation.servlet.common.service.ServletOutputStreamInstrumentation;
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
        new SnippetResponseBodyInstrumentation(
            BASE_PACKAGE, adviceClassName(".response.Servlet5ResponseBodyAdvice"), Container.JETTY),
        new SnippetResponseBodyInstrumentation(
            BASE_PACKAGE,
            adviceClassName(".response.Servlet5ResponseBodyAdvice"),
            Container.JETTY_EE10_CONTEXT),
        new SnippetResponseBodyInstrumentation(
            BASE_PACKAGE,
            adviceClassName(".response.Servlet5ResponseBodyAdvice"),
            Container.TOMCAT),
        new HttpServletResponseInstrumentation(
            BASE_PACKAGE, adviceClassName(".response.ResponseSendAdvice")));
  }

  private static String adviceClassName(String suffix) {
    return JakartaServletInstrumentationModule.class.getPackage().getName() + suffix;
  }
}
