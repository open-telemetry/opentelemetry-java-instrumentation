/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.integration.v4_1;

import static java.util.logging.Level.FINE;

import com.google.errorprone.annotations.CanIgnoreReturnValue;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.spring.integration.v4_1.internal.SpringIntegrationHandoff;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Logger;
import javax.annotation.Nullable;
import org.springframework.aop.framework.Advised;
import org.springframework.aop.support.AopUtils;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.MessageHeaders;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.ErrorMessage;
import org.springframework.messaging.support.ExecutorChannelInterceptor;
import org.springframework.messaging.support.ExecutorSubscribableChannel;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.messaging.support.NativeMessageHeaderAccessor;
import org.springframework.util.LinkedMultiValueMap;

final class TracingChannelInterceptor implements ExecutorChannelInterceptor {

  private static final Logger logger = Logger.getLogger(TracingChannelInterceptor.class.getName());

  @Nullable
  private static final Class<?> DIRECT_WITH_ATTRIBUTES_CHANNEL_CLASS =
      getDirectWithAttributesChannelClass();

  @Nullable
  private static final Class<?> ABSTRACT_EXECUTOR_CHANNEL_CLASS = getAbstractExecutorChannelClass();

  @Nullable
  private static final Field INTEGRATION_CHANNEL_EXECUTOR_FIELD =
      getIntegrationChannelExecutorField(ABSTRACT_EXECUTOR_CHANNEL_CLASS);

  @Nullable
  private static final MethodHandle CHANNEL_GET_ATTRIBUTE_MH =
      getChannelAttributeMh(DIRECT_WITH_ATTRIBUTES_CHANNEL_CLASS);

  @Nullable
  private static final MethodHandle INTEGRATION_CHANNEL_GET_INTERCEPTORS_MH =
      getIntegrationChannelInterceptorsMh();

  @Nullable private static final Method CREATE_ACCESSOR_METHOD = getCreateAccessorMethod();

  @Nullable private static final Field ID_GENERATOR_FIELD = getAccessorField("idGenerator");

  @Nullable private static final Field ENABLE_TIMESTAMP_FIELD = getAccessorField("enableTimestamp");

  @Nullable
  private static Class<?> getDirectWithAttributesChannelClass() {
    try {
      return Class.forName(
          "org.springframework.cloud.stream.messaging.DirectWithAttributesChannel");
    } catch (ClassNotFoundException ignored) {
      return null;
    }
  }

  @Nullable
  private static Class<?> getAbstractExecutorChannelClass() {
    try {
      return Class.forName(
          "org.springframework.integration.channel.AbstractExecutorChannel",
          false,
          TracingChannelInterceptor.class.getClassLoader());
    } catch (ClassNotFoundException ignored) {
      return null;
    }
  }

  @Nullable
  private static Field getIntegrationChannelExecutorField(@Nullable Class<?> channelClass) {
    if (channelClass == null) {
      return null;
    }
    try {
      Field field = channelClass.getDeclaredField("executor");
      field.setAccessible(true);
      return field;
    } catch (ReflectiveOperationException | RuntimeException e) {
      logger.log(FINE, "Unable to access the Spring Integration channel executor", e);
      return null;
    }
  }

  @Nullable
  private static MethodHandle getChannelAttributeMh(
      @Nullable Class<?> directWithAttributesChannelClass) {
    if (directWithAttributesChannelClass == null) {
      return null;
    }

    try {
      return MethodHandles.lookup()
          .findVirtual(
              directWithAttributesChannelClass,
              "getAttribute",
              MethodType.methodType(Object.class, String.class));
    } catch (NoSuchMethodException | IllegalAccessException ignored) {
      return null;
    }
  }

  @Nullable
  private static MethodHandle getIntegrationChannelInterceptorsMh() {
    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
    MethodType methodType = MethodType.methodType(List.class);
    try {
      return lookup.findVirtual(
          org.springframework.integration.channel.AbstractMessageChannel.class,
          "getChannelInterceptors",
          methodType);
    } catch (NoSuchMethodException | IllegalAccessException ignored) {
      try {
        return lookup.findVirtual(
            org.springframework.integration.channel.AbstractMessageChannel.class,
            "getInterceptors",
            methodType);
      } catch (NoSuchMethodException | IllegalAccessException ignore) {
        return null;
      }
    }
  }

  @Nullable
  private static Method getCreateAccessorMethod() {
    try {
      // protected; accessor subclasses such as StompHeaderAccessor override it to copy themselves
      Method method =
          MessageHeaderAccessor.class.getDeclaredMethod("createAccessor", Message.class);
      method.setAccessible(true);
      return method;
    } catch (ReflectiveOperationException | RuntimeException e) {
      logger.log(FINE, "Unable to access MessageHeaderAccessor.createAccessor()", e);
      return null;
    }
  }

  @Nullable
  private static Field getAccessorField(String name) {
    try {
      // private; a MessageHeaderInitializer sets them to decide whether the headers get an id and a
      // timestamp when they are sealed
      Field field = MessageHeaderAccessor.class.getDeclaredField(name);
      field.setAccessible(true);
      return field;
    } catch (ReflectiveOperationException | RuntimeException e) {
      logger.log(FINE, "Unable to access MessageHeaderAccessor." + name, e);
      return null;
    }
  }

  private final ContextPropagators propagators;
  private final MessageHeadersGetter getter = new MessageHeadersGetter();
  private final Instrumenter<MessageWithChannel, Void> consumerInstrumenter;
  private final Instrumenter<MessageWithChannel, Void> producerInstrumenter;
  private final boolean producerSpanEnabled;

  TracingChannelInterceptor(
      ContextPropagators propagators,
      Instrumenter<MessageWithChannel, Void> consumerInstrumenter,
      Instrumenter<MessageWithChannel, Void> producerInstrumenter,
      boolean producerSpanEnabled) {
    this.propagators = propagators;
    this.consumerInstrumenter = consumerInstrumenter;
    this.producerInstrumenter = producerInstrumenter;
    this.producerSpanEnabled = producerSpanEnabled;
  }

  @Override
  public Message<?> preSend(Message<?> message, MessageChannel messageChannel) {
    int interceptorCount = interceptorCount(messageChannel);
    if (MessageInvocation.enterDuplicateSend(message, messageChannel, interceptorCount)) {
      // GlobalChannelInterceptorProcessor.afterSingletonsInstantiated() adds the global
      // interceptors for every bean name / channel pair, which means it's possible that this
      // interceptor is added twice to the same channel if the channel is registered twice under
      // different bean names
      //
      // there's an option for this class to implement VetoCapableInterceptor and prevent itself
      // from being registered if it's already registered, but the VetoCapableInterceptor interface
      // broke backwards compatibility in 5.2.0, and the version prior to 5.2.0 takes a parameter
      // of type ChannelInterceptorAware which doesn't exist after 5.2.0, and while it's possible to
      // implement both at the same time (since we compile using 4.1.0), muzzle doesn't like the
      // missing class type when running testLatestDeps
      return message;
    }

    boolean outputChannel = isSpringCloudStreamOutputChannel(messageChannel);
    Context parentContext = Context.current();
    MessageWithChannel messageWithChannel = MessageWithChannel.create(message, messageChannel);
    Context context = parentContext;
    Context telemetryContext = null;
    Instrumenter<MessageWithChannel, Void> instrumenter = null;
    boolean processingInvocation = false;

    if (outputChannel && producerSpanEnabled) {
      if (producerInstrumenter.shouldStart(parentContext, messageWithChannel)) {
        telemetryContext = producerInstrumenter.start(parentContext, messageWithChannel);
        context = telemetryContext;
        instrumenter = producerInstrumenter;
      }
    } else if (!outputChannel && !supportsHandlerInterception(messageChannel)) {
      processingInvocation = true;
      if (isChannelProcessingEligible(parentContext, message)
          && consumerInstrumenter.shouldStart(parentContext, messageWithChannel)) {
        telemetryContext = startConsumer(parentContext, messageWithChannel);
        context = telemetryContext;
        instrumenter = consumerInstrumenter;
      }
    }

    MessageHeaderAccessor messageHeaderAccessor = createMutableHeaderAccessor(message);
    propagators
        .getTextMapPropagator()
        .inject(context, messageHeaderAccessor, MessageHeadersSetter.INSTANCE);
    Message<?> outputMessage = createMessageWithHeaders(message, messageHeaderAccessor);

    if (instrumenter != null || processingInvocation) {
      MessageInvocation.start(
          outputMessage, null, messageWithChannel, context, telemetryContext, instrumenter);
    } else {
      MessageInvocation.startNoopSend(messageChannel);
    }
    return outputMessage;
  }

  private static boolean isChannelProcessingEligible(Context currentContext, Message<?> message) {
    return !SpringIntegrationHandoff.isCurrent(message)
        || MessageInvocation.currentUsesLowerProcessing(
            currentContext, SpringIntegrationHandoff.currentLowerProcessing());
  }

  @Override
  public void postSend(Message<?> message, MessageChannel messageChannel, boolean sent) {}

  @Override
  public void afterSendCompletion(
      Message<?> message, MessageChannel messageChannel, boolean sent, Exception e) {
    MessageInvocation.endSend(messageChannel, e);
  }

  @Override
  public boolean preReceive(MessageChannel messageChannel) {
    return true;
  }

  @Override
  @CanIgnoreReturnValue
  public Message<?> postReceive(Message<?> message, MessageChannel messageChannel) {
    return message;
  }

  @Override
  public void afterReceiveCompletion(
      Message<?> message, MessageChannel messageChannel, Exception e) {}

  @Override
  @CanIgnoreReturnValue
  public Message<?> beforeHandle(
      Message<?> message, MessageChannel channel, MessageHandler handler) {
    if (MessageInvocation.enterDuplicateHandler(
        message, channel, handler, interceptorCount(channel))) {
      // see comment explaining the same conditional in preSend()
      return message;
    }

    MessageWithChannel messageWithChannel = MessageWithChannel.create(message, channel);
    Context ambientContext = Context.current();
    Context parentContext =
        propagators.getTextMapPropagator().extract(ambientContext, messageWithChannel, getter);

    Context context = parentContext;
    Context telemetryContext = null;
    Instrumenter<MessageWithChannel, Void> instrumenter = null;
    boolean sameSendInvocation =
        MessageInvocation.currentIsSendFor(ambientContext, message, channel);
    if (!isSpringCloudStreamOutputChannel(channel)
        && !sameSendInvocation
        && consumerInstrumenter.shouldStart(parentContext, messageWithChannel)) {
      telemetryContext = startConsumer(parentContext, messageWithChannel);
      context = telemetryContext;
      instrumenter = consumerInstrumenter;
    }

    MessageHeaderAccessor messageHeaderAccessor = createMutableHeaderAccessor(message);
    propagators
        .getTextMapPropagator()
        .inject(context, messageHeaderAccessor, MessageHeadersSetter.INSTANCE);
    Message<?> outputMessage = createMessageWithHeaders(message, messageHeaderAccessor);
    MessageInvocation.start(
        outputMessage, handler, messageWithChannel, context, telemetryContext, instrumenter);
    return outputMessage;
  }

  private Context startConsumer(Context parentContext, MessageWithChannel messageWithChannel) {
    try (Scope ignored = Context.root().makeCurrent()) {
      return consumerInstrumenter.start(parentContext, messageWithChannel);
    }
  }

  @Override
  public void afterMessageHandled(
      Message<?> message, MessageChannel channel, MessageHandler handler, Exception ex) {
    MessageInvocation.endHandler(channel, handler, ex);
  }

  private static MessageHeaderAccessor createMutableHeaderAccessor(Message<?> message) {
    MessageHeaderAccessor headerAccessor = new MessageHeaderAccessor(message);
    headerAccessor.setLeaveMutable(true);
    copyNativeHeaders(headerAccessor);
    return headerAccessor;
  }

  private static void copyNativeHeaders(MessageHeaderAccessor headerAccessor) {
    Object nativeMap = headerAccessor.getHeader(NativeMessageHeaderAccessor.NATIVE_HEADERS);
    if (nativeMap != null) {
      @SuppressWarnings("unchecked") // cast to actual type
      Map<String, List<String>> map = (Map<String, List<String>>) nativeMap;
      // copy the value lists too: a later interceptor may add to them through a mutable accessor
      LinkedMultiValueMap<String, String> copy = new LinkedMultiValueMap<>(map.size());
      for (Map.Entry<String, List<String>> entry : map.entrySet()) {
        List<String> values = entry.getValue();
        copy.put(entry.getKey(), values == null ? null : new ArrayList<>(values));
      }
      // setHeader compares maps by value, so remove the shared map before replacing it.
      headerAccessor.setHeader(NativeMessageHeaderAccessor.NATIVE_HEADERS, null);
      headerAccessor.setHeader(NativeMessageHeaderAccessor.NATIVE_HEADERS, copy);
    }
  }

  private static Message<?> createMessageWithHeaders(
      Message<?> message, MessageHeaderAccessor messageHeaderAccessor) {
    MessageHeaderAccessor boundAccessor =
        MessageHeaderAccessor.getAccessor(message, MessageHeaderAccessor.class);
    // MessageBuilder keeps the original message of an ErrorMessage
    if (boundAccessor == null || message instanceof ErrorMessage) {
      return MessageBuilder.fromMessage(message)
          .copyHeaders(messageHeaderAccessor.toMessageHeaders())
          .build();
    }
    Map<String, Object> headers = messageHeaderAccessor.toMap();
    if (!headersChanged(message.getHeaders(), headers)) {
      // as MessageBuilder.build() does, pass on the original message when nothing was injected
      return message;
    }

    // MessageBuilder would build the message with plain MessageHeaders, so Spring code that looks
    // up the accessor bound to the headers, such as StompSubProtocolHandler and
    // StompBrokerRelayMessageHandler, would no longer find it. Bind the headers to a copy of the
    // accessor instead, which keeps its type and leaves the caller's message unchanged.
    MessageHeaderAccessor outputAccessor = copyAccessor(boundAccessor, message);
    // the copy shares its native header lists with the caller's message, and copyHeaders() would
    // keep them when our copy of the native headers is equal, so remove them first
    outputAccessor.setHeader(NativeMessageHeaderAccessor.NATIVE_HEADERS, null);
    outputAccessor.copyHeaders(headers);
    // later interceptors may still modify a mutable accessor in place, until a channel interceptor
    // such as ImmutableMessageChannelInterceptor seals it
    outputAccessor.setLeaveMutable(boundAccessor.isMutable());
    return MessageBuilder.createMessage(message.getPayload(), outputAccessor.getMessageHeaders());
  }

  // the same check MessageBuilder uses to decide whether copying the headers changed anything
  private static boolean headersChanged(MessageHeaders original, Map<String, Object> headers) {
    for (Map.Entry<String, Object> entry : headers.entrySet()) {
      if (!Objects.equals(entry.getValue(), original.get(entry.getKey()))) {
        return true;
      }
    }
    return false;
  }

  private static MessageHeaderAccessor copyAccessor(
      MessageHeaderAccessor accessor, Message<?> message) {
    MessageHeaderAccessor copy = createAccessorCopy(accessor, message);
    copyIdAndTimestampSettings(accessor, copy);
    return copy;
  }

  // A copy of a SimpMessageHeaderAccessor, such as a StompHeaderAccessor, is initialized with
  // SiMP's defaults, which add neither an id nor a timestamp, in place of the settings that the
  // application's initializer gave the original, so carry those over.
  private static void copyIdAndTimestampSettings(
      MessageHeaderAccessor accessor, MessageHeaderAccessor copy) {
    if (ID_GENERATOR_FIELD == null || ENABLE_TIMESTAMP_FIELD == null) {
      return;
    }
    try {
      ID_GENERATOR_FIELD.set(copy, ID_GENERATOR_FIELD.get(accessor));
      ENABLE_TIMESTAMP_FIELD.setBoolean(copy, ENABLE_TIMESTAMP_FIELD.getBoolean(accessor));
    } catch (IllegalAccessException | RuntimeException e) {
      logger.log(FINE, "Unable to copy the message id and timestamp settings", e);
    }
  }

  private static MessageHeaderAccessor createAccessorCopy(
      MessageHeaderAccessor accessor, Message<?> message) {
    if (!accessor.isMutable()) {
      // creates the copy with createAccessor(), which keeps the accessor's type
      return MessageHeaderAccessor.getMutableAccessor(message);
    }
    // getMutableAccessor() would return the caller's own accessor here
    if (CREATE_ACCESSOR_METHOD != null) {
      try {
        return (MessageHeaderAccessor) CREATE_ACCESSOR_METHOD.invoke(accessor, message);
      } catch (ReflectiveOperationException | RuntimeException e) {
        logger.log(FINE, "Unable to copy the message header accessor", e);
      }
    }
    return new MessageHeaderAccessor(message);
  }

  private static boolean isSpringCloudStreamOutputChannel(MessageChannel messageChannel) {
    return "output".equals(getSpringCloudStreamChannelType(messageChannel));
  }

  @Nullable
  private static Object getSpringCloudStreamChannelType(MessageChannel messageChannel) {
    if (DIRECT_WITH_ATTRIBUTES_CHANNEL_CLASS == null || CHANNEL_GET_ATTRIBUTE_MH == null) {
      return null;
    }

    messageChannel = unwrapProxy(messageChannel);
    if (!DIRECT_WITH_ATTRIBUTES_CHANNEL_CLASS.isInstance(messageChannel)) {
      return null;
    }

    try {
      return CHANNEL_GET_ATTRIBUTE_MH.invoke(messageChannel, "type");
    } catch (Throwable ignored) {
      return null;
    }
  }

  private static boolean supportsHandlerInterception(MessageChannel messageChannel) {
    messageChannel = unwrapProxy(messageChannel);
    if (messageChannel instanceof ExecutorSubscribableChannel) {
      return true;
    }
    if (ABSTRACT_EXECUTOR_CHANNEL_CLASS == null
        || INTEGRATION_CHANNEL_EXECUTOR_FIELD == null
        || !ABSTRACT_EXECUTOR_CHANNEL_CLASS.isInstance(messageChannel)) {
      return false;
    }
    try {
      return INTEGRATION_CHANNEL_EXECUTOR_FIELD.get(messageChannel) != null;
    } catch (IllegalAccessException e) {
      logger.log(FINE, "Unable to read the Spring Integration channel executor", e);
      return false;
    }
  }

  private int interceptorCount(MessageChannel messageChannel) {
    messageChannel = unwrapProxy(messageChannel);
    List<ChannelInterceptor> interceptors;
    if (messageChannel instanceof org.springframework.integration.channel.AbstractMessageChannel) {
      interceptors = getIntegrationChannelInterceptors(messageChannel);
    } else if (messageChannel
        instanceof org.springframework.messaging.support.AbstractMessageChannel) {
      interceptors =
          ((org.springframework.messaging.support.AbstractMessageChannel) messageChannel)
              .getInterceptors();
    } else {
      return 1;
    }
    if (interceptors == null) {
      return 1;
    }

    int count = 0;
    for (ChannelInterceptor interceptor : interceptors) {
      if (interceptor == this) {
        count++;
      }
    }
    return Math.max(count, 1);
  }

  @Nullable
  @SuppressWarnings("unchecked") // MethodHandle returns List<ChannelInterceptor>
  private static List<ChannelInterceptor> getIntegrationChannelInterceptors(
      MessageChannel messageChannel) {
    if (INTEGRATION_CHANNEL_GET_INTERCEPTORS_MH == null) {
      return null;
    }
    try {
      return (List<ChannelInterceptor>)
          INTEGRATION_CHANNEL_GET_INTERCEPTORS_MH.invoke(messageChannel);
    } catch (Throwable ignored) {
      return null;
    }
  }

  // unwrap spring aop proxy
  // based on org.springframework.test.util.AopTestUtils#getTargetObject
  @SuppressWarnings("unchecked")
  public static <T> T unwrapProxy(T candidate) {
    try {
      if (AopUtils.isAopProxy(candidate) && candidate instanceof Advised) {
        Object target = ((Advised) candidate).getTargetSource().getTarget();
        if (target != null) {
          return (T) target;
        }
      }

      return candidate;
    } catch (Throwable ignored) {
      return candidate;
    }
  }
}
