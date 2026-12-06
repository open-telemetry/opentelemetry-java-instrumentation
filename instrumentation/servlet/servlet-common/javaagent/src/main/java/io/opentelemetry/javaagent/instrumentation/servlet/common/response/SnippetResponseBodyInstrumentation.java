/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.common.response;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

public final class SnippetResponseBodyInstrumentation implements TypeInstrumentation {
  private final String basePackage;
  private final String adviceName;
  private final boolean dispatcher;

  public SnippetResponseBodyInstrumentation(
      String basePackage, String adviceName, boolean dispatcher) {
    this.basePackage = basePackage;
    this.adviceName = adviceName;
    this.dispatcher = dispatcher;
  }

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed(basePackage + ".http.HttpServletResponse");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(
        named(basePackage + (dispatcher ? ".RequestDispatcher" : ".http.HttpServletResponse")));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    if (dispatcher) {
      transformer.applyAdviceToMethod(
          namedOneOf("forward", "include")
              .and(
                  takesArguments(
                      named(basePackage + ".ServletRequest"),
                      named(basePackage + ".ServletResponse"))),
          adviceName + "$Dispatch");
    } else {
      transformer.applyAdviceToMethod(
          namedOneOf("reset", "resetBuffer").and(takesArguments(0)), adviceName + "$Reset");
    }
  }
}
