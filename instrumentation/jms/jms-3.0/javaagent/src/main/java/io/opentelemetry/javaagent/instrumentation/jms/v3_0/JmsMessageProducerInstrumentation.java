/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jms.v3_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static io.opentelemetry.javaagent.instrumentation.jms.v3_0.JmsSingletons.producerInstrumenter;
import static net.bytebuddy.matcher.ElementMatchers.is;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.jms.common.v1_1.JmsSendOperation;
import io.opentelemetry.javaagent.instrumentation.jms.common.v1_1.MessageWithDestination;
import jakarta.jms.Destination;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageProducer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.asm.Advice.AssignReturned.ToArguments.ToArgument;
import net.bytebuddy.description.method.MethodDescription;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class JmsMessageProducerInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("jakarta.jms.MessageProducer");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("jakarta.jms.MessageProducer"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    ElementMatcher.Junction<MethodDescription> send = named("send").and(isPublic());

    transformer.applyAdviceToMethod(
        send.and(
            takesArguments(named("jakarta.jms.Message"))
                .or(
                    takesArguments(
                        named("jakarta.jms.Message"),
                        is(int.class),
                        is(int.class),
                        is(long.class)))),
        getClass().getName() + "$ProducerAdvice");
    transformer.applyAdviceToMethod(
        send.and(
            takesArguments(named("jakarta.jms.Destination"), named("jakarta.jms.Message"))
                .or(
                    takesArguments(
                        named("jakarta.jms.Destination"),
                        named("jakarta.jms.Message"),
                        is(int.class),
                        is(int.class),
                        is(long.class)))),
        getClass().getName() + "$ProducerWithDestinationAdvice");

    transformer.applyAdviceToMethod(
        send.and(
            takesArguments(named("jakarta.jms.Message"), named("jakarta.jms.CompletionListener"))),
        getClass().getName() + "$AsyncProducerAdvice");
    transformer.applyAdviceToMethod(
        send.and(
            takesArguments(
                named("jakarta.jms.Message"),
                is(int.class),
                is(int.class),
                is(long.class),
                named("jakarta.jms.CompletionListener"))),
        getClass().getName() + "$AsyncProducerWithOptionsAdvice");
    transformer.applyAdviceToMethod(
        send.and(
            takesArguments(
                named("jakarta.jms.Destination"),
                named("jakarta.jms.Message"),
                named("jakarta.jms.CompletionListener"))),
        getClass().getName() + "$AsyncProducerWithDestinationAdvice");
    transformer.applyAdviceToMethod(
        send.and(
            takesArguments(
                named("jakarta.jms.Destination"),
                named("jakarta.jms.Message"),
                is(int.class),
                is(int.class),
                is(long.class),
                named("jakarta.jms.CompletionListener"))),
        getClass().getName() + "$AsyncProducerWithDestinationAndOptionsAdvice");
  }

  public static class AdviceScope {
    private final CallDepth callDepth;
    @Nullable private final JmsSendOperation operation;
    @Nullable private final Object listener;
    @Nullable private final Scope scope;

    private AdviceScope(
        CallDepth callDepth,
        @Nullable JmsSendOperation operation,
        @Nullable Context context,
        @Nullable Object listener) {
      this.callDepth = callDepth;
      this.operation = operation;
      this.listener =
          operation == null ? listener : operation.wrapListener(listener, MessageProducer.class);
      this.scope = context == null ? null : context.makeCurrent();
    }

    public static AdviceScope start(
        MessageProducer producer, Message message, @Nullable Object listener) {
      Destination destination;
      try {
        destination = producer.getDestination();
      } catch (JMSException ignored) {
        destination = null;
      }
      return start(CallDepth.forClass(MessageProducer.class), destination, message, listener);
    }

    public static AdviceScope start(
        Destination destination, Message message, @Nullable Object listener) {
      return start(CallDepth.forClass(MessageProducer.class), destination, message, listener);
    }

    private static AdviceScope start(
        CallDepth callDepth,
        @Nullable Destination destination,
        Message message,
        @Nullable Object listener) {
      if (callDepth.getAndIncrement() > 0) {
        return new AdviceScope(callDepth, null, null, listener);
      }
      Context parentContext = Context.current();

      MessageWithDestination messageWithDestination =
          MessageWithDestination.create(
              JakartaMessageAdapter.create(message),
              destination == null ? null : JakartaDestinationAdapter.create(destination));
      if (!producerInstrumenter().shouldStart(parentContext, messageWithDestination)) {
        return new AdviceScope(callDepth, null, null, listener);
      }

      Context context = producerInstrumenter().start(parentContext, messageWithDestination);
      return new AdviceScope(
          callDepth,
          new JmsSendOperation(
              producerInstrumenter(), messageWithDestination, parentContext, context),
          context,
          listener);
    }

    @Nullable
    public Object listener() {
      return listener;
    }

    public void end(@Nullable Throwable throwable) {
      if (callDepth.decrementAndGet() > 0) {
        return;
      }
      if (scope == null || operation == null) {
        return;
      }

      scope.close();
      operation.endOnReturn(throwable);
    }
  }

  @SuppressWarnings("unused")
  public static class ProducerWithDestinationAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.Argument(0) Destination destination, @Advice.Argument(1) Message message) {
      return AdviceScope.start(destination, message, null);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable, @Advice.Enter @Nullable AdviceScope scope) {
      if (scope != null) {
        scope.end(throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ProducerAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.Argument(0) Message message, @Advice.This MessageProducer producer) {
      return AdviceScope.start(producer, message, null);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable, @Advice.Enter @Nullable AdviceScope scope) {
      if (scope != null) {
        scope.end(throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class AsyncProducerAdvice {

    @Advice.AssignReturned.ToArguments(@ToArgument(value = 1, index = 1))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object[] onEnter(
        @Advice.Argument(0) Message message,
        @Advice.Argument(1) @Nullable Object listener,
        @Advice.This MessageProducer producer) {
      AdviceScope scope = AdviceScope.start(producer, message, listener);
      return new Object[] {scope, scope.listener()};
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable Object[] enterResult) {
      if (enterResult != null) {
        ((AdviceScope) enterResult[0]).end(throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class AsyncProducerWithOptionsAdvice {

    @Advice.AssignReturned.ToArguments(@ToArgument(value = 4, index = 1))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object[] onEnter(
        @Advice.Argument(0) Message message,
        @Advice.Argument(4) @Nullable Object listener,
        @Advice.This MessageProducer producer) {
      AdviceScope scope = AdviceScope.start(producer, message, listener);
      return new Object[] {scope, scope.listener()};
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable Object[] enterResult) {
      if (enterResult != null) {
        ((AdviceScope) enterResult[0]).end(throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class AsyncProducerWithDestinationAdvice {

    @Advice.AssignReturned.ToArguments(@ToArgument(value = 2, index = 1))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object[] onEnter(
        @Advice.Argument(0) Destination destination,
        @Advice.Argument(1) Message message,
        @Advice.Argument(2) @Nullable Object listener) {
      AdviceScope scope = AdviceScope.start(destination, message, listener);
      return new Object[] {scope, scope.listener()};
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable Object[] enterResult) {
      if (enterResult != null) {
        ((AdviceScope) enterResult[0]).end(throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class AsyncProducerWithDestinationAndOptionsAdvice {

    @Advice.AssignReturned.ToArguments(@ToArgument(value = 5, index = 1))
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static Object[] onEnter(
        @Advice.Argument(0) Destination destination,
        @Advice.Argument(1) Message message,
        @Advice.Argument(5) @Nullable Object listener) {
      AdviceScope scope = AdviceScope.start(destination, message, listener);
      return new Object[] {scope, scope.listener()};
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable Object[] enterResult) {
      if (enterResult != null) {
        ((AdviceScope) enterResult[0]).end(throwable);
      }
    }
  }
}
