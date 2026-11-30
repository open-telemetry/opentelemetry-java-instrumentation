/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.tooling.bytebuddy;

import static net.bytebuddy.matcher.ElementMatchers.isMethod;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.util.concurrent.atomic.AtomicBoolean;
import net.bytebuddy.ByteBuddy;
import net.bytebuddy.agent.ByteBuddyAgent;
import net.bytebuddy.agent.builder.AgentBuilder;
import net.bytebuddy.agent.builder.ResettableClassFileTransformer;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.dynamic.ClassFileLocator;
import net.bytebuddy.dynamic.scaffold.MethodGraph;
import net.bytebuddy.utility.JavaModule;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

class MissingTypeTest {
  private static final Logger logger = LoggerFactory.getLogger(MissingTypeTest.class);

  private static ResettableClassFileTransformer transformer;
  private static final AtomicBoolean hasErrors = new AtomicBoolean(false);

  @BeforeAll
  static void setUp() {
    Advice.WithCustomMapping customMapping =
        Advice.withCustomMapping().with(new Advice.AssignReturned.Factory());
    AgentBuilder builder =
        new AgentBuilder.Default(
                new ByteBuddy().with(MethodGraph.Compiler.ForDeclaredMethods.INSTANCE))
            .with(AgentBuilder.TypeStrategy.Default.DECORATE)
            .disableClassFormatChanges()
            .with(AgentBuilder.RedefinitionStrategy.RETRANSFORMATION)
            .with(
                new AgentBuilder.Listener.Adapter() {
                  @Override
                  public void onError(
                      String typeName,
                      ClassLoader classLoader,
                      JavaModule module,
                      boolean loaded,
                      Throwable throwable) {
                    logger.error("Transformation error", throwable);
                    hasErrors.set(true);
                  }
                })
            .type(named(MissingTypeTest.class.getName() + "$SomeClass"))
            .transform(
                new AgentBuilder.Transformer.ForAdvice(customMapping)
                    .with(
                        new AgentBuilder.LocationStrategy.Simple(
                            ClassFileLocator.ForClassLoader.of(TestAdvice.class.getClassLoader())))
                    .advice(isMethod().and(named("isInstrumented")), TestAdvice.class.getName()));

    ByteBuddyAgent.install();
    transformer = builder.installOn(ByteBuddyAgent.getInstrumentation());
  }

  @AfterAll
  static void tearDown() {
    transformer.reset(
        ByteBuddyAgent.getInstrumentation(), AgentBuilder.RedefinitionStrategy.RETRANSFORMATION);
  }

  @Test
  void stringUtilsNotAvailable() {
    // these tests expect StringUtils to be missing from runtime class path
    try {
      Class.forName("org.apache.commons.lang3.StringUtils");
      fail("StringUtils should not be available during runtime");
    } catch (ClassNotFoundException ignored) {
      // ignore
    }
  }

  @Test
  void instrumented() {
    assertThat(SomeClass.isInstrumented()).isTrue();
  }

  @Test
  void hasNoErrors() {
    assertThat(hasErrors.get()).isFalse();
  }

  // StringUtils is missing from runtime class path
  static class SomeClass {
    public StringUtils stringUtils;

    public static boolean isInstrumented() {
      return false;
    }

    public void methodWithMissingParameterType(StringUtils stringUtils) {}

    public StringUtils methodWithMissingReturnType() {
      return null;
    }

    public static void staticMethodWithMissingParameterType(StringUtils stringUtils) {}

    public static StringUtils staticMethodWithMissingReturnType() {
      return null;
    }
  }

  @SuppressWarnings("unused")
  public static class TestAdvice {

    @AssignReturned.ToReturned
    @Advice.OnMethodExit
    public static boolean returnTrue() {
      return true;
    }
  }
}
