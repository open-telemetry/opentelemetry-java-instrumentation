/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.kafkaclients.v0_11;

import static net.bytebuddy.matcher.ElementMatchers.named;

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
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class ConsumerInterceptorsInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.apache.kafka.clients.consumer.internals.ConsumerInterceptors");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyTransformer(
        (builder, typeDescription, classLoader, javaModule, protectionDomain) ->
            builder.visit(
                new AsmVisitorWrapper.AbstractBase() {
                  @Override
                  public int mergeWriter(int flags) {
                    return flags | ClassWriter.COMPUTE_MAXS;
                  }

                  @Override
                  public ClassVisitor wrap(
                      TypeDescription instrumentedType,
                      ClassVisitor classVisitor,
                      Implementation.Context implementationContext,
                      TypePool typePool,
                      FieldList<FieldDescription.InDefinedShape> fields,
                      MethodList<?> methods,
                      int writerFlags,
                      int readerFlags) {
                    return new InterceptorDispatchClassVisitor(classVisitor);
                  }
                }));
  }

  private static class InterceptorDispatchClassVisitor extends ClassVisitor {
    private static final String ON_CONSUME_DESCRIPTOR =
        "(Lorg/apache/kafka/clients/consumer/ConsumerRecords;)"
            + "Lorg/apache/kafka/clients/consumer/ConsumerRecords;";

    InterceptorDispatchClassVisitor(ClassVisitor classVisitor) {
      super(AsmApi.VERSION, classVisitor);
    }

    @Override
    public MethodVisitor visitMethod(
        int access, String name, String descriptor, String signature, String[] exceptions) {
      MethodVisitor methodVisitor =
          super.visitMethod(access, name, descriptor, signature, exceptions);
      if (!"onConsume".equals(name) || !ON_CONSUME_DESCRIPTOR.equals(descriptor)) {
        return methodVisitor;
      }
      return new MethodVisitor(api, methodVisitor) {
        @Override
        public void visitMethodInsn(
            int opcode, String owner, String name, String descriptor, boolean isInterface) {
          boolean interceptorCallback =
              opcode == Opcodes.INVOKEINTERFACE
                  && "org/apache/kafka/clients/consumer/ConsumerInterceptor".equals(owner)
                  && "onConsume".equals(name)
                  && ON_CONSUME_DESCRIPTOR.equals(descriptor);
          if (interceptorCallback) {
            markRecords();
          }
          super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
          if (interceptorCallback) {
            markRecords();
          }
        }

        private void markRecords() {
          // Use the bootstrap bridge: isolated advice helpers are not visible to Kafka classes.
          super.visitInsn(Opcodes.DUP);
          super.visitMethodInsn(
              Opcodes.INVOKESTATIC,
              "io/opentelemetry/javaagent/bootstrap/kafka/KafkaConsumerPoll",
              "markInterceptorRecords",
              "(Ljava/lang/Object;)V",
              false);
        }
      };
    }
  }
}
