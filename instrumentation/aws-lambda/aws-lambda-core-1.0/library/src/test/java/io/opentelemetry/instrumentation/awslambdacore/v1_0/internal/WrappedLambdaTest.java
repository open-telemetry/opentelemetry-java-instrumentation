/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awslambdacore.v1_0.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

class WrappedLambdaTest {

  @Test
  void prefersMostParameters() throws NoSuchMethodException {
    WrappedLambda wrappedLambda = new WrappedLambda(OverloadedHandler.class, "handleRequest");

    assertThat(wrappedLambda.getRequestTargetMethod())
        .isEqualTo(OverloadedHandler.class.getMethod("handleRequest", String.class, int.class));
  }

  @Test
  void prefersContextAsLastParameter() throws NoSuchMethodException {
    WrappedLambda wrappedLambda = new WrappedLambda(ContextHandler.class, "handleRequest");

    assertThat(wrappedLambda.getRequestTargetMethod())
        .isEqualTo(ContextHandler.class.getMethod("handleRequest", String.class, Context.class));
  }

  @Test
  void prefersNonBridgeMethod() throws NoSuchMethodException {
    WrappedLambda wrappedLambda = new WrappedLambda(StringHandler.class, "handleRequest");

    assertThat(wrappedLambda.getRequestTargetMethod())
        .isEqualTo(StringHandler.class.getMethod("handleRequest", String.class, Context.class));
    assertThat(wrappedLambda.getRequestTargetMethod().isBridge()).isFalse();
  }

  @Test
  void preservesFirstMethodOnTie() {
    WrappedLambda wrappedLambda = new WrappedLambda(TiedHandler.class, "handleRequest");

    for (Method method : TiedHandler.class.getMethods()) {
      if (method.getName().equals("handleRequest")) {
        assertThat(wrappedLambda.getRequestTargetMethod()).isEqualTo(method);
        return;
      }
    }
    throw new AssertionError("Expected a handleRequest method");
  }

  @Test
  void reportsMissingMethod() {
    WrappedLambda wrappedLambda = new WrappedLambda(OverloadedHandler.class, "missing");

    assertThatIllegalStateException()
        .isThrownBy(wrappedLambda::getRequestTargetMethod)
        .withMessage("Method missing not found");
  }

  public static class OverloadedHandler {
    public void handleRequest() {}

    public void handleRequest(String input) {}

    public void handleRequest(String input, int count) {}
  }

  public static class ContextHandler {
    public void handleRequest(String input, int count) {}

    public void handleRequest(String input, Context context) {}
  }

  public static class StringHandler implements RequestHandler<String, String> {
    @Override
    public String handleRequest(String input, Context context) {
      return input;
    }
  }

  public static class TiedHandler {
    public void handleRequest(String input) {}

    public void handleRequest(Integer input) {}
  }
}
