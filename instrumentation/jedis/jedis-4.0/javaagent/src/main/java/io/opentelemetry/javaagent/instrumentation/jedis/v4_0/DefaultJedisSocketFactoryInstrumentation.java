/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v4_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static net.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.extension.instrumentation.internal.AsmApi;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.AsmVisitorWrapper;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisSocketFactory;

class DefaultJedisSocketFactoryInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("redis.clients.jedis.DefaultJedisSocketFactory");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isConstructor().and(takesArguments(0)),
        getClass().getName() + "$InitializedHostAndPortAdvice");
    transformer.applyAdviceToMethod(
        isConstructor().and(takesArgument(0, String.class)).and(takesArgument(1, int.class)),
        getClass().getName() + "$HostAndPortPartsAdvice");
    transformer.applyAdviceToMethod(
        isConstructor().and(takesArgument(0, named("redis.clients.jedis.HostAndPort"))),
        getClass().getName() + "$HostAndPortAdvice");
    transformer.applyAdviceToMethod(
        named("updateHostAndPort").and(takesArguments(named("redis.clients.jedis.HostAndPort"))),
        getClass().getName() + "$HostAndPortAdvice");

    transformer.applyTransformer((builder, type, loader, module, domain) ->
        builder.visit(
            new AsmVisitorWrapper.ForDeclaredMethods()
                .writerFlags(ClassWriter.COMPUTE_MAXS)
                .method(
                    named("getSocketHostAndPort").and(takesArguments(0)),
                    (instrumentedType, method, visitor, context, pool, writer, reader) ->
                        new MethodVisitor(AsmApi.VERSION, visitor) {
                          @Override
                          public void visitFieldInsn(
                              int opcode, String owner, String name, String descriptor) {
                            super.visitFieldInsn(opcode, owner, name, descriptor);
                            // Observe the value Jedis read, not a second read of the volatile
                            // field or the endpoint returned by the host mapper.
                            if (opcode == Opcodes.GETFIELD
                                && owner.equals("redis/clients/jedis/DefaultJedisSocketFactory")
                                && name.equals("hostAndPort")
                                && descriptor.equals("Lredis/clients/jedis/HostAndPort;")) {
                              super.visitInsn(Opcodes.DUP);
                              super.visitVarInsn(Opcodes.ALOAD, 0);
                              super.visitMethodInsn(
                                  Opcodes.INVOKESTATIC,
                                  JedisInstrumentationModule.CONNECT_ATTEMPT.replace('.', '/'),
                                  "capture",
                                  "(Lredis/clients/jedis/HostAndPort;Lredis/clients/jedis/JedisSocketFactory;)V",
                                  false);
                            }
                          }
                        })));
  }

  @SuppressWarnings("unused")
  public static class InitializedHostAndPortAdvice {

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This JedisSocketFactory socketFactory,
        @Advice.FieldValue("hostAndPort") @Nullable HostAndPort initializedHostAndPort) {
      if (initializedHostAndPort != null) {
        JedisConfiguredTargets.setSocketFactoryTarget(socketFactory, initializedHostAndPort);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class HostAndPortPartsAdvice {

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This JedisSocketFactory socketFactory,
        @Advice.Argument(0) String host,
        @Advice.Argument(1) int port) {
      JedisConfiguredTargets.setSocketFactoryTarget(socketFactory, new HostAndPort(host, port));
    }
  }

  @SuppressWarnings("unused")
  public static class HostAndPortAdvice {

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This JedisSocketFactory socketFactory,
        @Advice.Argument(0) @Nullable HostAndPort hostAndPort,
        @Advice.FieldValue("hostAndPort") @Nullable HostAndPort initializedHostAndPort) {
      HostAndPort configuredHostAndPort =
          hostAndPort != null ? hostAndPort : initializedHostAndPort;
      if (configuredHostAndPort != null) {
        JedisConfiguredTargets.setSocketFactoryTarget(socketFactory, configuredHostAndPort);
      }
    }
  }
}
