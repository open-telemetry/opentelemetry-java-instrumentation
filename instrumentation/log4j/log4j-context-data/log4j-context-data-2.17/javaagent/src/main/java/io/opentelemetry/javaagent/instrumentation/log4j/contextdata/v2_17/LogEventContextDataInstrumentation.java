/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.log4j.contextdata.v2_17;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.extension.instrumentation.internal.AsmApi;
import net.bytebuddy.asm.AsmVisitorWrapper;
import net.bytebuddy.description.field.FieldDescription;
import net.bytebuddy.description.field.FieldList;
import net.bytebuddy.description.method.MethodList;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.implementation.Implementation;
import net.bytebuddy.matcher.ElementMatcher;
import net.bytebuddy.pool.TypePool;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class LogEventContextDataInstrumentation implements TypeInstrumentation {
  private static final String INJECTOR_TYPE = "org.apache.logging.log4j.core.ContextDataInjector";
  private static final String INJECTOR = INJECTOR_TYPE.replace('.', '/');
  private static final String LOG_EVENT_FACTORY =
      "org.apache.logging.log4j.core.impl.LogEventFactory";
  private static final ElementMatcher<TypeDescription> implementsInjector =
      implementsInterface(named(INJECTOR_TYPE));
  private static final String INJECT_DESCRIPTOR =
      "(Ljava/util/List;Lorg/apache/logging/log4j/util/StringMap;)Lorg/apache/logging/log4j/util/StringMap;";

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed(LOG_EVENT_FACTORY);
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    // These classes call custom injectors on the logging thread, including inherited methods.
    return namedOneOf(
            "org.apache.logging.log4j.core.impl.Log4jLogEvent",
            "org.apache.logging.log4j.core.impl.ReusableLogEventFactory",
            "org.apache.logging.log4j.core.async.AsyncLogger",
            "org.apache.logging.log4j.core.async.RingBufferLogEventTranslator")
        .or(implementsInterface(named(LOG_EVENT_FACTORY)));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyTransformer(
        (builder, type, loader, module, domain) -> builder.visit(new ContextDataCallSites()));
  }

  private static class ContextDataCallSites extends AsmVisitorWrapper.AbstractBase {
    @Override
    public ClassVisitor wrap(
        TypeDescription instrumentedType,
        ClassVisitor visitor,
        Implementation.Context context,
        TypePool typePool,
        FieldList<FieldDescription.InDefinedShape> fields,
        MethodList<?> methods,
        int writerFlags,
        int readerFlags) {
      return new ClassVisitor(AsmApi.VERSION, visitor) {
        @Override
        public MethodVisitor visitMethod(
            int access, String name, String descriptor, String signature, String[] exceptions) {
          return new MethodVisitor(
              api, super.visitMethod(access, name, descriptor, signature, exceptions)) {
            @Override
            public void visitMethodInsn(
                int opcode, String owner, String name, String descriptor, boolean isInterface) {
              if ((opcode == Opcodes.INVOKEINTERFACE || opcode == Opcodes.INVOKEVIRTUAL)
                  && name.equals("injectContextData")
                  && descriptor.equals(INJECT_DESCRIPTOR)
                  && isInjector(owner, typePool)) {
                // Pass the original receiver as the first argument, preserving the stack shape.
                super.visitMethodInsn(
                    Opcodes.INVOKESTATIC,
                    Log4j2InstrumentationModule.CONTEXT_DATA_BRIDGE.replace('.', '/'),
                    name,
                    "(L" + INJECTOR + ";" + INJECT_DESCRIPTOR.substring(1),
                    false);
              } else {
                super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
              }
            }
          };
        }
      };
    }
  }

  private static boolean isInjector(String owner, TypePool typePool) {
    if (owner.equals(INJECTOR)) {
      return true;
    }
    // Custom factories may call the concrete injector type directly.
    TypePool.Resolution resolution = typePool.describe(owner.replace('/', '.'));
    return resolution.isResolved() && implementsInjector.matches(resolution.resolve());
  }
}
