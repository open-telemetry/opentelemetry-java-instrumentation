/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.common.response;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

public final class SnippetResponseBodyInstrumentation implements TypeInstrumentation {
  public enum Container {
    JETTY,
    JETTY_EE10_CONTEXT,
    TOMCAT
  }

  static final String JETTY_RESPONSE = "org.eclipse.jetty.server.Response";
  static final String JETTY_EE9_RESPONSE = "org.eclipse.jetty.ee9.nested.Response";
  static final String JETTY_EE10_RESPONSE = "org.eclipse.jetty.ee10.servlet.ServletApiResponse";
  private static final String JETTY_EE10_CONTEXT_RESPONSE =
      "org.eclipse.jetty.ee10.servlet.ServletContextResponse";
  private static final String TOMCAT_RESPONSE = "org.apache.catalina.connector.Response";

  private final String basePackage;
  private final String adviceName;
  private final Container container;

  public SnippetResponseBodyInstrumentation(
      String basePackage, String adviceName, Container container) {
    this.basePackage = basePackage;
    this.adviceName = adviceName;
    this.container = container;
  }

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed(basePackage + ".http.HttpServletResponse");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    switch (container) {
      case JETTY:
        return namedOneOf(JETTY_RESPONSE, JETTY_EE9_RESPONSE, JETTY_EE10_RESPONSE)
            .and(implementsInterface(named(basePackage + ".http.HttpServletResponse")));
      case TOMCAT:
        return named(TOMCAT_RESPONSE)
            .and(implementsInterface(named(basePackage + ".http.HttpServletResponse")));
      case JETTY_EE10_CONTEXT:
        return named(JETTY_EE10_CONTEXT_RESPONSE);
    }
    throw new IllegalStateException("Unsupported servlet container: " + container);
  }

  @Override
  public void transform(TypeTransformer transformer) {
    switch (container) {
      case JETTY:
        transformer.applyAdviceToMethod(
            namedOneOf("reset", "resetBuffer", "resetContent", "resetForForward", "fwdReset")
                .and(takesArguments(0)),
            adviceName + "$JettyReset");
        applyLengthAdvice(transformer, adviceName + "$JettyLength");
        transformer.applyAdviceToMethod(
            named("setHeader")
                .and(takesArguments(2))
                .and(takesArgument(0, named("org.eclipse.jetty.http.HttpHeader")))
                .and(takesArgument(1, String.class)),
            adviceName + "$JettyLength");
        break;
      case TOMCAT:
        transformer.applyAdviceToMethod(
            named("reset")
                .and(takesArguments(0))
                .or(named("resetBuffer").and(takesArguments(boolean.class))),
            adviceName + "$TomcatReset");
        transformer.applyAdviceToMethod(
            namedOneOf("getWriter", "getOutputStream").and(takesArguments(0)),
            adviceName + "$TomcatOutput");
        applyLengthAdvice(transformer, adviceName + "$TomcatLength");
        break;
      case JETTY_EE10_CONTEXT:
        transformer.applyAdviceToMethod(
            namedOneOf("reset", "resetContent", "resetForForward").and(takesArguments(0)),
            adviceName + "$JettyContextReset");
        break;
    }
  }

  private static void applyLengthAdvice(TypeTransformer transformer, String adviceClass) {
    transformer.applyAdviceToMethod(
        namedOneOf("setContentLength", "setContentLengthLong", "setLongContentLength")
            .and(takesArguments(1))
            .or(
                namedOneOf("setHeader", "addHeader")
                    .and(takesArguments(String.class, String.class)))
            .or(
                namedOneOf("setIntHeader", "addIntHeader")
                    .and(takesArguments(String.class, int.class))),
        adviceClass);
  }
}
