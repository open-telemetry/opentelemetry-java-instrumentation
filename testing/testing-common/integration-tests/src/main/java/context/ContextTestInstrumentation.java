/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package context;

import static context.ContextTestSingletons.CONTEXT;
import static context.ContextTestSingletons.INTEGER;
import static context.ContextTestSingletons.INTERFACE_INTEGER;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasSuperType;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import library.KeyClass;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class ContextTestInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("library.KeyClass");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return hasSuperType(named("library.KeyClass"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("isInstrumented"), getClass().getName() + "$MarkInstrumentedAdvice");
    transformer.applyAdviceToMethod(
        named("incrementContextCount"), getClass().getName() + "$StoreAndIncrementApiUsageAdvice");
    transformer.applyAdviceToMethod(
        named("getContextCount"), getClass().getName() + "$GetApiUsageAdvice");
    transformer.applyAdviceToMethod(
        named("putContextCount").and(takesArgument(0, int.class)),
        getClass().getName() + "$PutApiUsageAdvice");
    transformer.applyAdviceToMethod(
        named("removeContextCount"), getClass().getName() + "$RemoveApiUsageAdvice");
    transformer.applyAdviceToMethod(
        named("useMultipleFields"), getClass().getName() + "$UseMultipleFieldsAdvice");
  }

  @SuppressWarnings("unused")
  public static class MarkInstrumentedAdvice {
    @AssignReturned.ToReturned
    @Advice.OnMethodExit(inline = false)
    public static boolean methodExit() {
      return true;
    }
  }

  @SuppressWarnings("unused")
  public static class StoreAndIncrementApiUsageAdvice {
    @AssignReturned.ToReturned
    @Advice.OnMethodExit(inline = false)
    public static int methodExit(@Advice.This KeyClass thiz) {
      Context context = CONTEXT.get(thiz);
      if (context == null) {
        context = new Context();
        CONTEXT.set(thiz, context);
      }

      return ++context.count;
    }
  }

  @SuppressWarnings("unused")
  public static class GetApiUsageAdvice {

    @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class, inline = false)
    public static boolean methodEnter() {
      // always skip original method body
      return true;
    }

    @AssignReturned.ToReturned
    @Advice.OnMethodExit(inline = false)
    public static int methodExit(@Advice.This KeyClass thiz) {
      Context context = CONTEXT.get(thiz);
      return context == null ? 0 : context.count;
    }
  }

  @SuppressWarnings("unused")
  public static class PutApiUsageAdvice {
    @Advice.OnMethodExit(inline = false)
    public static void methodExit(@Advice.This KeyClass thiz, @Advice.Argument(0) int value) {
      Context context = new Context();
      context.count = value;
      CONTEXT.set(thiz, context);
    }
  }

  @SuppressWarnings("unused")
  public static class RemoveApiUsageAdvice {
    @Advice.OnMethodExit(inline = false)
    public static void methodExit(@Advice.This KeyClass thiz) {
      CONTEXT.set(thiz, null);
    }
  }

  @SuppressWarnings("unused")
  public static class UseMultipleFieldsAdvice {
    @Advice.OnMethodExit(inline = false)
    public static void methodExit(@Advice.This KeyClass thiz) {
      Context context = CONTEXT.get(thiz);
      int count = context == null ? 0 : context.count;
      INTEGER.set(thiz, count);
      INTERFACE_INTEGER.set(thiz, count);
    }
  }
}
