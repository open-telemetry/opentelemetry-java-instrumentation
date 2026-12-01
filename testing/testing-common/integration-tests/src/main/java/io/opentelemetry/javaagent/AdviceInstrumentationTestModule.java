/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent;

import static java.util.Collections.singletonList;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import com.google.auto.service.AutoService;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.List;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned.ToArguments.ToArgument;
import net.bytebuddy.asm.Advice.AssignReturned.ToFields.ToField;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class AdviceInstrumentationTestModule extends InstrumentationModule {

  public AdviceInstrumentationTestModule() {
    super("advice-test");
  }

  @Override
  public List<TypeInstrumentation> typeInstrumentations() {
    return singletonList(new Instrumentation());
  }

  @Override
  public boolean isHelperClass(String className) {
    return className.equals(LocalHelper.class.getName());
  }

  static class Instrumentation implements TypeInstrumentation {

    @Override
    public ElementMatcher<TypeDescription> typeMatcher() {
      return named("advice.AdviceInstrumentationTest");
    }

    @Override
    public void transform(TypeTransformer transformer) {
      String prefix = getClass().getName();
      transformer.applyAdviceToMethod(
          named("assignToFieldViaReturn").and(takesArgument(0, String.class)),
          prefix + "$AssignFieldViaReturnAdvice");
      transformer.applyAdviceToMethod(
          named("assignToFieldViaArray").and(takesArgument(0, String.class)),
          prefix + "$AssignFieldViaArrayAdvice");
      transformer.applyAdviceToMethod(
          named("assignToArgumentViaReturn").and(takesArguments(String.class, String.class)),
          prefix + "$AssignArgumentViaReturnAdvice");
      transformer.applyAdviceToMethod(
          named("assignToArgumentViaArray").and(takesArguments(String.class, String.class)),
          prefix + "$AssignArgumentViaArrayAdvice");
      transformer.applyAdviceToMethod(
          named("assignToReturnViaReturn").and(takesArgument(0, String.class)),
          prefix + "$AssignReturnViaReturnAdvice");
      transformer.applyAdviceToMethod(
          named("assignToReturnViaArray").and(takesArgument(0, String.class)),
          prefix + "$AssignReturnViaArrayAdvice");
      transformer.applyAdviceToMethod(
          named("getHelperClass").and(takesArgument(0, boolean.class)),
          prefix + "$GetHelperClassAdvice");
      transformer.applyAdviceToMethod(named("exceptionPlease"), prefix + "$ThrowExceptionAdvice");
      transformer.applyAdviceToMethod(
          named("noExceptionPlease"), prefix + "$SuppressExceptionAdvice");
      transformer.applyAdviceToMethod(
          named("instrumentWithErasedTypes"), prefix + "$SignatureErasureAdvice");
    }

    @SuppressWarnings({"unused"})
    public static class AssignFieldViaReturnAdvice {

      @Advice.OnMethodEnter(inline = false)
      @Advice.AssignReturned.ToFields(@ToField(value = "privateField"))
      public static String onEnter(@Advice.Argument(0) String toAssign) {
        return toAssign;
      }
    }

    @SuppressWarnings({"unused"})
    public static class AssignFieldViaArrayAdvice {

      @Advice.OnMethodEnter(inline = false)
      @Advice.AssignReturned.ToFields(@ToField(value = "privateField", index = 1))
      public static Object[] onEnter(@Advice.Argument(0) String toAssign) {
        return new Object[] {"ignoreme", toAssign};
      }
    }

    @SuppressWarnings({"unused"})
    public static class AssignArgumentViaReturnAdvice {

      @Advice.OnMethodEnter(inline = false)
      @Advice.AssignReturned.ToArguments(@ToArgument(value = 0))
      public static String onEnter(@Advice.Argument(1) String toAssign) {
        return toAssign;
      }
    }

    @SuppressWarnings({"unused"})
    public static class AssignArgumentViaArrayAdvice {

      @Advice.OnMethodEnter(inline = false)
      @Advice.AssignReturned.ToArguments(@ToArgument(value = 0, index = 1))
      public static Object[] onEnter(@Advice.Argument(1) String toAssign) {
        return new Object[] {"ignoreme", toAssign};
      }
    }

    @SuppressWarnings({"unused"})
    public static class AssignReturnViaReturnAdvice {

      @Advice.OnMethodExit(inline = false)
      @Advice.AssignReturned.ToReturned
      public static String onExit(@Advice.Argument(0) String toAssign) {
        return toAssign;
      }
    }

    @SuppressWarnings({"unused"})
    public static class AssignReturnViaArrayAdvice {

      @Advice.OnMethodExit(inline = false)
      @Advice.AssignReturned.ToReturned(index = 1)
      public static Object[] onExit(@Advice.Argument(0) String toAssign) {
        return new Object[] {"ignoreme", toAssign};
      }
    }

    @SuppressWarnings({"unused"})
    public static class GetHelperClassAdvice {

      @Advice.OnMethodExit(inline = false)
      @Advice.AssignReturned.ToReturned
      public static Class<?> onExit(@Advice.Argument(0) boolean localHelper) {
        if (localHelper) {
          return LocalHelper.class;
        } else {
          return GlobalHelper.class;
        }
      }
    }

    @SuppressWarnings("unused")
    public static class ThrowExceptionAdvice {
      @SuppressWarnings("ThrowSpecificExceptions")
      @Advice.OnMethodExit(inline = false)
      public static void onMethodExit() {
        throw new RuntimeException("This exception should not be suppressed");
      }
    }

    @SuppressWarnings({"unused", "ThrowSpecificExceptions"})
    public static class SuppressExceptionAdvice {
      @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
      public static void onMethodEnter() {
        throw new RuntimeException("This exception should be suppressed");
      }

      @Advice.OnMethodExit(
          suppress = Throwable.class,
          onThrowable = Throwable.class,
          inline = false)
      public static void onMethodExit() {
        throw new RuntimeException("This exception should be suppressed");
      }
    }

    @SuppressWarnings({"unused", "ThrowSpecificExceptions"})
    public static class SignatureErasureAdvice {
      @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
      public static LocalHelper onMethodEnter() {
        return new LocalHelper();
      }

      @Advice.AssignReturned.ToReturned
      @Advice.OnMethodExit(
          suppress = Throwable.class,
          onThrowable = Throwable.class,
          inline = false)
      public static LocalHelper onMethodExit(@Advice.Enter LocalHelper enterVal) {
        return enterVal;
      }
    }
  }

  public static class GlobalHelper {}

  public static class LocalHelper {}
}
