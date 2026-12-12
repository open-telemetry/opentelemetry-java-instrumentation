/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.integration.v4_1;

import static io.opentelemetry.api.common.AttributeKey.stringArrayKey;
import static io.opentelemetry.instrumentation.testing.GlobalTraceUtil.runWithSpan;
import static io.opentelemetry.instrumentation.testing.util.TestLatestDeps.testLatestDeps;
import static io.opentelemetry.javaagent.instrumentation.spring.integration.v4_1.SpringIntegrationTestHelper.assertProcessMetrics;
import static io.opentelemetry.javaagent.instrumentation.spring.integration.v4_1.SpringIntegrationTestHelper.messagingAttributes;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static java.util.Collections.singletonList;
import static java.util.Collections.singletonMap;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.trace.data.SpanData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.integration.channel.PublishSubscribeChannel;
import org.springframework.integration.channel.interceptor.GlobalChannelInterceptorWrapper;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageHandler;
import org.springframework.messaging.SubscribableChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.ExecutorSubscribableChannel;
import org.springframework.messaging.support.IdTimestampMessageHeaderInitializer;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.messaging.support.NativeMessageHeaderAccessor;
import org.springframework.util.AlternativeJdkIdGenerator;
import org.springframework.util.LinkedMultiValueMap;

abstract class AbstractSpringIntegrationTracingTest {

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private final InstrumentationExtension testing;

  private final Class<?> additionalContextClass;

  private ConfigurableApplicationContext applicationContext;

  AbstractSpringIntegrationTracingTest(
      InstrumentationExtension testing, Class<?> additionalContextClass) {
    this.testing = testing;
    this.additionalContextClass = additionalContextClass;
  }

  @BeforeEach
  void setUp() {
    List<Class<?>> contextClasses = new ArrayList<>();
    contextClasses.add(MessageChannelsConfig.class);
    if (additionalContextClass != null) {
      contextClasses.add(additionalContextClass);
    }
    SpringApplication springApplication =
        new SpringApplication(contextClasses.toArray(new Class<?>[0]));
    springApplication.setDefaultProperties(
        singletonMap("spring.main.web-application-type", "none"));
    applicationContext = springApplication.run();
    cleanup.deferCleanup(applicationContext);
  }

  @ParameterizedTest
  @CsvSource(
      value = {"directChannel,application.directChannel", "executorChannel,executorChannel"},
      delimiter = ',')
  void shouldPropagateContext(String channelName, String destinationName) {
    SubscribableChannel channel =
        applicationContext.getBean(channelName, SubscribableChannel.class);

    CapturingMessageHandler messageHandler = new CapturingMessageHandler();
    channel.subscribe(messageHandler);

    channel.send(MessageBuilder.withPayload("test").build());

    Message<?> capturedMessage = messageHandler.join();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> {
              span.hasName("process " + destinationName)
                  .hasKind(SpanKind.CONSUMER)
                  .hasAttributesSatisfyingExactly(messagingAttributes("process", destinationName));
              verifyCorrectSpanWasPropagated(capturedMessage, trace.getSpan(0));
            },
            span -> span.hasName("handler").hasParent(trace.getSpan(0))));

    assertProcessMetrics(testing, destinationName, false);

    channel.unsubscribe(messageHandler);
  }

  @Test
  void shouldTraceSynchronousPublishSubscribeDispatch() {
    PublishSubscribeChannel channel = new PublishSubscribeChannel();
    channel.setBeanName("publishSubscribeChannel");
    channel.addInterceptor(
        applicationContext.getBean(GlobalChannelInterceptorWrapper.class).getChannelInterceptor());
    channel.subscribe(message -> runWithSpan("firstHandler", () -> {}));
    channel.subscribe(message -> runWithSpan("secondHandler", () -> {}));

    Context before = Context.current();
    channel.send(MessageBuilder.withPayload("test").build());
    assertThat(Context.current()).isSameAs(before);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("process publishSubscribeChannel")
                    .hasKind(SpanKind.CONSUMER)
                    .hasAttributesSatisfyingExactly(
                        messagingAttributes("process", "publishSubscribeChannel")),
            span -> span.hasName("firstHandler").hasParent(trace.getSpan(0)),
            span -> span.hasName("secondHandler").hasParent(trace.getSpan(0))));

    assertProcessMetrics(testing, "publishSubscribeChannel", false);
  }

  @Test
  void shouldTraceEachPublishSubscribeExecutorHandler() {
    assumeTrue(testLatestDeps());
    PublishSubscribeChannel channel = new PublishSubscribeChannel(Runnable::run);
    channel.setBeanName("publishSubscribeChannel");
    channel.setBeanFactory(applicationContext.getBeanFactory());
    channel.addInterceptor(
        applicationContext.getBean(GlobalChannelInterceptorWrapper.class).getChannelInterceptor());
    channel.afterPropertiesSet();
    channel.subscribe(message -> runWithSpan("firstHandler", () -> {}));
    channel.subscribe(message -> runWithSpan("secondHandler", () -> {}));

    Context before = Context.current();
    testing.runWithSpan("parent", () -> channel.send(MessageBuilder.withPayload("test").build()));
    assertThat(Context.current()).isSameAs(before);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span ->
                span.hasName("process publishSubscribeChannel")
                    .hasParent(trace.getSpan(0))
                    .hasKind(SpanKind.CONSUMER)
                    .hasAttributesSatisfyingExactly(
                        messagingAttributes("process", "publishSubscribeChannel")),
            span -> span.hasName("firstHandler").hasParent(trace.getSpan(1)),
            span ->
                span.hasName("process publishSubscribeChannel")
                    .hasParent(trace.getSpan(0))
                    .hasKind(SpanKind.CONSUMER)
                    .hasAttributesSatisfyingExactly(
                        messagingAttributes("process", "publishSubscribeChannel")),
            span -> span.hasName("secondHandler").hasParent(trace.getSpan(3))));

    assertProcessMetrics(testing, "publishSubscribeChannel", false, 2);
  }

  @Test
  void shouldRecordFailedProcessMetrics() {
    SubscribableChannel channel =
        applicationContext.getBean("directChannel", SubscribableChannel.class);
    channel.subscribe(message -> {
      throw new IllegalStateException("test");
    });

    assertThatThrownBy(() -> channel.send(MessageBuilder.withPayload("test").build()))
        .isInstanceOf(RuntimeException.class);

    assertProcessMetrics(testing, "application.directChannel", true);
  }

  @Test
  void shouldNotAddInterceptorTwice() {
    SubscribableChannel channel =
        applicationContext.getBean("directChannel1", SubscribableChannel.class);

    CapturingMessageHandler messageHandler = new CapturingMessageHandler();
    channel.subscribe(messageHandler);

    channel.send(MessageBuilder.withPayload("test").build());

    Message<?> capturedMessage = messageHandler.join();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> {
              span.hasName("process application.directChannel2")
                  .hasKind(SpanKind.CONSUMER)
                  .hasAttributesSatisfyingExactly(
                      messagingAttributes("process", "application.directChannel2"));
              verifyCorrectSpanWasPropagated(capturedMessage, trace.getSpan(0));
            },
            span -> span.hasName("handler").hasParent(trace.getSpan(0))));

    channel.unsubscribe(messageHandler);
  }

  @Test
  void shouldCreateProcessSpanWhenThereIsAnUnrelatedSpanInTheContext() {
    SubscribableChannel channel =
        applicationContext.getBean("directChannel", SubscribableChannel.class);

    CapturingMessageHandler messageHandler = new CapturingMessageHandler();
    channel.subscribe(messageHandler);

    testing.runWithSpan(
        "parent",
        () -> {
          channel.send(MessageBuilder.withPayload("test").build());
        });

    messageHandler.join();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span ->
                span.hasName("process application.directChannel")
                    .hasParent(trace.getSpan(0))
                    .hasKind(SpanKind.CONSUMER)
                    .hasAttributesSatisfyingExactly(
                        messagingAttributes("process", "application.directChannel")),
            span -> span.hasName("handler").hasParent(trace.getSpan(1))));

    assertProcessMetrics(testing, "application.directChannel", false);

    channel.unsubscribe(messageHandler);
  }

  @Test
  void shouldHandleMultipleMessageChannelsInAchain() {
    SubscribableChannel channel1 =
        applicationContext.getBean("linkedChannel1", SubscribableChannel.class);
    SubscribableChannel channel2 =
        applicationContext.getBean("linkedChannel2", SubscribableChannel.class);

    CapturingMessageHandler messageHandler = new CapturingMessageHandler();
    channel2.subscribe(messageHandler);

    channel1.send(MessageBuilder.withPayload("test").build());

    Message<?> capturedMessage = messageHandler.join();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> {
              span.hasName("process application.linkedChannel1")
                  .hasKind(SpanKind.CONSUMER)
                  .hasAttributesSatisfyingExactly(
                      messagingAttributes("process", "application.linkedChannel1"));
              verifyCorrectSpanWasPropagated(capturedMessage, trace.getSpan(0));
            },
            span -> span.hasName("handler").hasParent(trace.getSpan(0))));

    channel2.unsubscribe(messageHandler);
  }

  @Test
  void shouldSuppressNestedDispatchOnTheSameChannel() {
    SubscribableChannel channel =
        applicationContext.getBean("directChannel", SubscribableChannel.class);

    MessageHandler messageHandler =
        message -> {
          if (!message.getHeaders().containsKey("nested")) {
            channel.send(MessageBuilder.fromMessage(message).setHeader("nested", true).build());
          } else {
            runWithSpan("handler", () -> {});
          }
        };
    channel.subscribe(messageHandler);

    channel.send(MessageBuilder.withPayload("test").build());

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("process application.directChannel")
                    .hasKind(SpanKind.CONSUMER)
                    .hasAttributesSatisfyingExactly(
                        messagingAttributes("process", "application.directChannel")),
            span -> span.hasName("handler").hasParent(trace.getSpan(0))));

    channel.unsubscribe(messageHandler);
  }

  @Test
  void shouldBalanceDuplicateCallbacksForNestedSameChannelDispatch() {
    SubscribableChannel channel =
        applicationContext.getBean("directChannel1", SubscribableChannel.class);

    MessageHandler messageHandler =
        message -> {
          if (!message.getHeaders().containsKey("nested")) {
            channel.send(MessageBuilder.fromMessage(message).setHeader("nested", true).build());
            runWithSpan("outerAfterNested", () -> {});
          } else {
            runWithSpan("nestedHandler", () -> {});
          }
        };
    channel.subscribe(messageHandler);

    Context before = Context.current();
    channel.send(MessageBuilder.withPayload("test").build());
    assertThat(Context.current()).isSameAs(before);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("process application.directChannel2")
                    .hasKind(SpanKind.CONSUMER)
                    .hasAttributesSatisfyingExactly(
                        messagingAttributes("process", "application.directChannel2")),
            span -> span.hasName("nestedHandler").hasParent(trace.getSpan(0)),
            span -> span.hasName("outerAfterNested").hasParent(trace.getSpan(0))));

    assertProcessMetrics(testing, "application.directChannel2", false);

    channel.unsubscribe(messageHandler);
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3})
  void shouldSuppressNestedDispatchOfSameMessage(int interceptorCount) {
    ExecutorSubscribableChannel channel = new ExecutorSubscribableChannel(Runnable::run);
    channel.setBeanName("duplicateExecutorChannel");
    ChannelInterceptor interceptor =
        applicationContext.getBean(GlobalChannelInterceptorWrapper.class).getChannelInterceptor();
    for (int i = 0; i < interceptorCount; i++) {
      channel.addInterceptor(interceptor);
    }

    AtomicBoolean nested = new AtomicBoolean();
    MessageHandler messageHandler =
        message -> {
          if (nested.compareAndSet(false, true)) {
            channel.send(message);
            runWithSpan("outerAfterNested", () -> {});
          } else {
            runWithSpan("nestedHandler", () -> {});
          }
        };
    channel.subscribe(messageHandler);

    Context before = Context.current();
    channel.send(MessageBuilder.withPayload("test").build());
    assertThat(Context.current()).isSameAs(before);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("process duplicateExecutorChannel")
                    .hasKind(SpanKind.CONSUMER)
                    .hasAttributesSatisfyingExactly(
                        messagingAttributes("process", "duplicateExecutorChannel")),
            span -> span.hasName("nestedHandler").hasParent(trace.getSpan(0)),
            span -> span.hasName("outerAfterNested").hasParent(trace.getSpan(0))));

    assertProcessMetrics(testing, "duplicateExecutorChannel", false);

    channel.unsubscribe(messageHandler);
  }

  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3})
  void shouldSuppressNestedDirectDispatchOfSameMessage(int interceptorCount) {
    DirectChannel channel = new DirectChannel();
    channel.setBeanName("duplicateDirectChannel");
    ChannelInterceptor interceptor =
        applicationContext.getBean(GlobalChannelInterceptorWrapper.class).getChannelInterceptor();
    for (int i = 0; i < interceptorCount; i++) {
      channel.addInterceptor(interceptor);
    }

    AtomicBoolean nested = new AtomicBoolean();
    MessageHandler messageHandler =
        message -> {
          if (nested.compareAndSet(false, true)) {
            channel.send(message);
            runWithSpan("outerAfterNested", () -> {});
          } else {
            runWithSpan("nestedHandler", () -> {});
          }
        };
    channel.subscribe(messageHandler);

    Context before = Context.current();
    channel.send(MessageBuilder.withPayload("test").build());
    assertThat(Context.current()).isSameAs(before);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("process duplicateDirectChannel")
                    .hasKind(SpanKind.CONSUMER)
                    .hasAttributesSatisfyingExactly(
                        messagingAttributes("process", "duplicateDirectChannel")),
            span -> span.hasName("nestedHandler").hasParent(trace.getSpan(0)),
            span -> span.hasName("outerAfterNested").hasParent(trace.getSpan(0))));

    assertProcessMetrics(testing, "duplicateDirectChannel", false);

    channel.unsubscribe(messageHandler);
  }

  @Test
  void suppressedNestedFailureDoesNotCompleteOuterInvocation() {
    SubscribableChannel channel =
        applicationContext.getBean("directChannel1", SubscribableChannel.class);
    MessageHandler messageHandler =
        message -> {
          if (message.getHeaders().containsKey("nested")) {
            throw new IllegalStateException("nested failure");
          }
          assertThatThrownBy(() ->
                  channel.send(
                      MessageBuilder.fromMessage(message).setHeader("nested", true).build()))
              .isInstanceOf(RuntimeException.class);
          runWithSpan("outerAfterNested", () -> {});
        };
    channel.subscribe(messageHandler);

    Context before = Context.current();
    channel.send(MessageBuilder.withPayload("test").build());
    assertThat(Context.current()).isSameAs(before);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("process application.directChannel2")
                    .hasKind(SpanKind.CONSUMER)
                    .hasAttributesSatisfyingExactly(
                        messagingAttributes("process", "application.directChannel2")),
            span -> span.hasName("outerAfterNested").hasParent(trace.getSpan(0))));
    assertProcessMetrics(testing, "application.directChannel2", false);

    channel.unsubscribe(messageHandler);
  }

  @Test
  void shouldTraceEachExecutorChannelHandler() throws InterruptedException {
    SubscribableChannel channel =
        applicationContext.getBean("executorChannel", SubscribableChannel.class);
    CountDownLatch handled = new CountDownLatch(2);
    MessageHandler firstHandler =
        message ->
            runWithSpan(
                "firstHandler",
                () -> {
                  handled.countDown();
                });
    MessageHandler secondHandler =
        message ->
            runWithSpan(
                "secondHandler",
                () -> {
                  handled.countDown();
                });
    channel.subscribe(firstHandler);
    channel.subscribe(secondHandler);

    testing.runWithSpan("parent", () -> channel.send(MessageBuilder.withPayload("test").build()));

    assertThat(handled.await(10, SECONDS)).isTrue();
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span ->
                span.hasName("process executorChannel")
                    .hasParent(trace.getSpan(0))
                    .hasKind(SpanKind.CONSUMER)
                    .hasAttributesSatisfyingExactly(
                        messagingAttributes("process", "executorChannel")),
            span -> span.hasName("firstHandler").hasParent(trace.getSpan(1)),
            span ->
                span.hasName("process executorChannel")
                    .hasParent(trace.getSpan(0))
                    .hasKind(SpanKind.CONSUMER)
                    .hasAttributesSatisfyingExactly(
                        messagingAttributes("process", "executorChannel")),
            span -> span.hasName("secondHandler").hasParent(trace.getSpan(3))));

    assertProcessMetrics(testing, "executorChannel", false, 2);

    channel.unsubscribe(firstHandler);
    channel.unsubscribe(secondHandler);
  }

  @Test
  void captureMessageHeader() {
    SubscribableChannel channel =
        applicationContext.getBean("directChannel", SubscribableChannel.class);

    CapturingMessageHandler messageHandler = new CapturingMessageHandler();
    channel.subscribe(messageHandler);

    channel.send(
        MessageBuilder.withPayload("test")
            .setHeader("Test-Message-Header", "test")
            .setHeader("Uncaptured-Header", "password")
            .build());

    Message<?> capturedMessage = messageHandler.join();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> {
              span.hasName("process application.directChannel")
                  .hasKind(SpanKind.CONSUMER)
                  .hasAttributesSatisfyingExactly(
                      messagingAttributes(
                          "process",
                          "application.directChannel",
                          equalTo(
                              stringArrayKey("messaging.header.Test-Message-Header"),
                              singletonList("test"))));
              verifyCorrectSpanWasPropagated(capturedMessage, trace.getSpan(0));
            },
            span -> span.hasName("handler").hasParent(trace.getSpan(0))));

    channel.unsubscribe(messageHandler);
  }

  @ParameterizedTest
  @CsvSource({"false,false", "false,true", "true,false", "true,true"})
  void shouldIsolateNativeHeadersForEachExecutorHandler(
      boolean mutableHeaders, boolean mutableNativeHeaders) {
    ExecutorSubscribableChannel channel = new ExecutorSubscribableChannel(Runnable::run);
    channel.setBeanName("nativeHeadersChannel");
    channel.addInterceptor(
        applicationContext.getBean(GlobalChannelInterceptorWrapper.class).getChannelInterceptor());
    AtomicReference<Message<?>> firstMessage = new AtomicReference<>();
    AtomicReference<Message<?>> secondMessage = new AtomicReference<>();
    channel.subscribe(message -> {
      firstMessage.set(message);
      runWithSpan("firstHandler", () -> {});
    });
    channel.subscribe(message -> {
      secondMessage.set(message);
      runWithSpan("secondHandler", () -> {});
    });

    Map<String, List<String>> nativeHeaders =
        mutableNativeHeaders
            ? new LinkedMultiValueMap<>(singletonMap("custom", singletonList("value")))
            : singletonMap("custom", singletonList("value"));
    MessageHeaderAccessor accessor = new MessageHeaderAccessor();
    accessor.setHeader(NativeMessageHeaderAccessor.NATIVE_HEADERS, nativeHeaders);
    accessor.setLeaveMutable(mutableHeaders);
    Message<String> message = MessageBuilder.createMessage("test", accessor.getMessageHeaders());

    Context before = Context.current();
    testing.runWithSpan("parent", () -> channel.send(message));
    assertThat(Context.current()).isSameAs(before);

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span -> {
              span.hasName("process nativeHeadersChannel")
                  .hasParent(trace.getSpan(0))
                  .hasKind(SpanKind.CONSUMER)
                  .hasAttributesSatisfyingExactly(
                      messagingAttributes("process", "nativeHeadersChannel"));
              verifyCorrectSpanWasPropagated(firstMessage.get(), trace.getSpan(1));
            },
            span -> span.hasName("firstHandler").hasParent(trace.getSpan(1)),
            span -> {
              span.hasName("process nativeHeadersChannel")
                  .hasParent(trace.getSpan(0))
                  .hasKind(SpanKind.CONSUMER)
                  .hasAttributesSatisfyingExactly(
                      messagingAttributes("process", "nativeHeadersChannel"));
              verifyCorrectSpanWasPropagated(secondMessage.get(), trace.getSpan(3));
            },
            span -> span.hasName("secondHandler").hasParent(trace.getSpan(3))));

    assertThat(message.getHeaders()).doesNotContainKey("traceparent");
    assertThat(nativeHeaders)
        .containsExactlyEntriesOf(singletonMap("custom", singletonList("value")));
    Map<?, ?> firstNativeHeaders =
        firstMessage.get().getHeaders().get(NativeMessageHeaderAccessor.NATIVE_HEADERS, Map.class);
    Map<?, ?> secondNativeHeaders =
        secondMessage.get().getHeaders().get(NativeMessageHeaderAccessor.NATIVE_HEADERS, Map.class);
    assertThat(firstNativeHeaders).isNotSameAs(nativeHeaders).isNotSameAs(secondNativeHeaders);
    assertThat(secondNativeHeaders).isNotSameAs(nativeHeaders);
    assertThat(firstNativeHeaders.get("traceparent"))
        .isEqualTo(singletonList(firstMessage.get().getHeaders().get("traceparent")));
    assertThat(secondNativeHeaders.get("traceparent"))
        .isEqualTo(singletonList(secondMessage.get().getHeaders().get("traceparent")));

    assertProcessMetrics(testing, "nativeHeadersChannel", false, 2);
  }

  // StompSubProtocolHandler sends client frames to clientInboundChannel with a mutable accessor
  // that the channel's interceptors may modify, and other messages, such as the DISCONNECT for a
  // closed session, with a sealed one. Spring code downstream looks up the accessor by its type.
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void shouldPreserveStompHeaderAccessor(boolean mutableHeaders) {
    AtomicReference<StompHeaderAccessor> interceptorAccessor = new AtomicReference<>();
    SubscribableChannel channel = createStompChannel(interceptorAccessor);
    CapturingMessageHandler messageHandler = new CapturingMessageHandler();
    channel.subscribe(messageHandler);

    StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
    accessor.setAcceptVersion("1.2");
    accessor.setSessionId("session");
    accessor.setNativeHeader("custom", "original");
    // as StompSubProtocolHandler.setHeaderInitializer() does, turn on the id and timestamp headers,
    // which SiMP accessors leave out by default
    IdTimestampMessageHeaderInitializer headerInitializer =
        new IdTimestampMessageHeaderInitializer();
    headerInitializer.setIdGenerator(new AlternativeJdkIdGenerator());
    headerInitializer.setEnableTimestamp(true);
    headerInitializer.initHeaders(accessor);
    accessor.setLeaveMutable(mutableHeaders);
    Message<byte[]> message =
        MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    if (!mutableHeaders) {
      assertThat(message.getHeaders().getId()).isNotNull();
    }

    testing.runWithSpan("parent", () -> channel.send(message));
    Message<?> capturedMessage = messageHandler.join();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span -> {
              span.hasName("process stompChannel")
                  .hasParent(trace.getSpan(0))
                  .hasKind(SpanKind.CONSUMER)
                  .hasAttributesSatisfyingExactly(messagingAttributes("process", "stompChannel"));
              verifyCorrectSpanWasPropagated(capturedMessage, trace.getSpan(1));
            },
            span -> span.hasName("handler").hasParent(trace.getSpan(1))));

    StompHeaderAccessor interceptedAccessor = interceptorAccessor.get();
    assertThat(interceptedAccessor).isNotNull().isNotSameAs(accessor);
    assertThat(interceptedAccessor.isMutable()).isEqualTo(mutableHeaders);
    assertThat(interceptedAccessor.getFirstNativeHeader("traceparent")).isNotNull();

    StompHeaderAccessor receivedAccessor =
        MessageHeaderAccessor.getAccessor(capturedMessage, StompHeaderAccessor.class);
    assertThat(receivedAccessor).isNotNull();
    assertThat(receivedAccessor.getCommand()).isEqualTo(StompCommand.CONNECT);
    assertThat(receivedAccessor.getAcceptVersion()).containsExactly("1.2");
    assertThat(receivedAccessor.getSessionId()).isEqualTo("session");
    assertThat(receivedAccessor.getFirstNativeHeader("traceparent"))
        .isEqualTo(capturedMessage.getHeaders().get("traceparent"));
    // the headers get their id and timestamp when they are sealed, as the original's would
    receivedAccessor.setImmutable();
    assertThat(capturedMessage.getHeaders().getId()).isNotNull();
    assertThat(capturedMessage.getHeaders().getTimestamp()).isNotNull();

    if (mutableHeaders) {
      // the interceptor added to the native headers of its copy of the accessor
      assertThat(interceptedAccessor.getNativeHeader("custom"))
          .containsExactly("original", "added");
      assertThat(interceptedAccessor.getNativeHeader("traceparent")).hasSize(2);
    }

    assertThat(message.getHeaders()).doesNotContainKey("traceparent");
    assertThat(accessor.getNativeHeader("custom")).containsExactly("original");
    assertThat(accessor.getNativeHeader("traceparent")).isNull();
    assertThat(accessor.isMutable()).isEqualTo(mutableHeaders);
  }

  // StompSubProtocolHandler learns the user that an interceptor sets on a CONNECT through a
  // callback registered on its own accessor.
  @Test
  void shouldPassOnStompMessageWhenThereIsNoContextToInject() {
    AtomicReference<StompHeaderAccessor> interceptorAccessor = new AtomicReference<>();
    SubscribableChannel channel = createStompChannel(interceptorAccessor);
    CapturingMessageHandler messageHandler = new CapturingMessageHandler();
    channel.subscribe(messageHandler);

    StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
    accessor.setLeaveMutable(true);
    channel.send(MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders()));
    messageHandler.join();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("process stompChannel").hasKind(SpanKind.CONSUMER),
            span -> span.hasName("handler").hasParent(trace.getSpan(0))));

    assertThat(interceptorAccessor.get()).isSameAs(accessor);
  }

  // the message is rebuilt for the top-level header even though its native headers already hold
  // the injected value, so the copy of the accessor must not keep the sender's native header lists
  @Test
  void shouldIsolateStompNativeHeadersWhenNativeTraceparentIsAlreadyPresent() {
    AtomicReference<StompHeaderAccessor> interceptorAccessor = new AtomicReference<>();
    SubscribableChannel channel = createStompChannel(interceptorAccessor);
    CapturingMessageHandler messageHandler = new CapturingMessageHandler();
    channel.subscribe(messageHandler);

    StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SEND);
    accessor.setNativeHeader("custom", "original");
    accessor.setLeaveMutable(true);

    testing.runWithSpan(
        "parent",
        () -> {
          Map<String, String> carrier = new HashMap<>();
          testing
              .getOpenTelemetry()
              .getPropagators()
              .getTextMapPropagator()
              .inject(Context.current(), carrier, Map::put);
          accessor.setNativeHeader("traceparent", carrier.get("traceparent"));
          channel.send(MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders()));
        });
    Message<?> capturedMessage = messageHandler.join();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent"),
            span -> {
              span.hasName("process stompChannel")
                  .hasParent(trace.getSpan(0))
                  .hasKind(SpanKind.CONSUMER);
              verifyCorrectSpanWasPropagated(capturedMessage, trace.getSpan(1));
            },
            span -> span.hasName("handler").hasParent(trace.getSpan(1))));

    StompHeaderAccessor interceptedAccessor = interceptorAccessor.get();
    assertThat(interceptedAccessor).isNotNull().isNotSameAs(accessor);
    assertThat(interceptedAccessor.getNativeHeader("custom")).containsExactly("original", "added");
    assertThat(accessor.getNativeHeader("custom")).containsExactly("original");
    assertThat(accessor.getNativeHeader("traceparent")).hasSize(1);
  }

  private SubscribableChannel createStompChannel(
      AtomicReference<StompHeaderAccessor> interceptorAccessor) {
    ExecutorSubscribableChannel channel = new ExecutorSubscribableChannel(Runnable::run);
    channel.setBeanName("stompChannel");
    channel.addInterceptor(
        applicationContext.getBean(GlobalChannelInterceptorWrapper.class).getChannelInterceptor());
    channel.addInterceptor(new StompAccessorCapturingInterceptor(interceptorAccessor));
    return channel;
  }

  static void verifyCorrectSpanWasPropagated(Message<?> capturedMessage, SpanData parentSpan) {
    String propagatedSpan = (String) capturedMessage.getHeaders().get("traceparent");
    assertThat(propagatedSpan).contains(parentSpan.getTraceId());
    assertThat(propagatedSpan).contains(parentSpan.getSpanId());
  }

  // an application interceptor that runs after ours, like one that authenticates a CONNECT
  private static class StompAccessorCapturingInterceptor implements ChannelInterceptor {

    private final AtomicReference<StompHeaderAccessor> accessor;

    StompAccessorCapturingInterceptor(AtomicReference<StompHeaderAccessor> accessor) {
      this.accessor = accessor;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
      StompHeaderAccessor stompAccessor =
          MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
      accessor.set(stompAccessor);
      // a mutable accessor may be modified in place, which must not reach the sender's message
      if (stompAccessor != null
          && stompAccessor.isMutable()
          && stompAccessor.getNativeHeader("traceparent") != null) {
        stompAccessor.addNativeHeader("custom", "added");
        stompAccessor.addNativeHeader("traceparent", "added");
      }
      return message;
    }
  }

  @SpringBootConfiguration
  @EnableAutoConfiguration
  public static class MessageChannelsConfig {

    private final SubscribableChannel problematicSharedChannel = new DirectChannel();

    @Bean
    public SubscribableChannel directChannel() {
      return new DirectChannel();
    }

    @Bean
    public SubscribableChannel directChannel1() {
      return problematicSharedChannel;
    }

    @Bean
    public SubscribableChannel directChannel2() {
      return problematicSharedChannel;
    }

    @Bean(destroyMethod = "shutdownNow")
    public ExecutorService executorChannelExecutor() {
      return Executors.newSingleThreadExecutor();
    }

    @Bean
    public SubscribableChannel executorChannel(GlobalChannelInterceptorWrapper otelInterceptor) {
      ExecutorSubscribableChannel channel =
          new ExecutorSubscribableChannel(executorChannelExecutor());
      if (!testLatestDeps()) {
        // spring does not inject the interceptor in 4.1 because ExecutorSubscribableChannel isn't
        // ChannelInterceptorAware
        // in later versions spring injects the global interceptor into InterceptableChannel (which
        // ExecutorSubscribableChannel is)
        channel.addInterceptor(otelInterceptor.getChannelInterceptor());
      }
      return channel;
    }

    @Bean
    public SubscribableChannel linkedChannel1() {
      return new DirectChannel();
    }

    @Bean
    public SubscribableChannel linkedChannel2() {
      return new DirectChannel();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void initialize() {
      linkedChannel1().subscribe(message -> linkedChannel2().send(message));
    }
  }
}
