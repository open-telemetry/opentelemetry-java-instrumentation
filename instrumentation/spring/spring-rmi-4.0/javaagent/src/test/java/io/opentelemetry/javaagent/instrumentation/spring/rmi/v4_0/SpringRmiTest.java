/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.rmi.v4_0;

import static io.opentelemetry.api.impl.InstrumentationUtil.suppressInstrumentation;
import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeSchemaUrl;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.ExceptionAttributes.EXCEPTION_MESSAGE;
import static io.opentelemetry.semconv.ExceptionAttributes.EXCEPTION_STACKTRACE;
import static io.opentelemetry.semconv.ExceptionAttributes.EXCEPTION_TYPE;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD_ORIGINAL;
import static io.opentelemetry.semconv.RpcAttributes.RPC_SYSTEM_NAME;
import static java.util.Arrays.asList;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowable;

import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.instrumentation.test.utils.PortUtils;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.instrumentation.testing.junit.InstrumentationExtension;
import io.opentelemetry.sdk.testing.assertj.SpanDataAssert;
import io.opentelemetry.sdk.trace.data.StatusData;
import io.opentelemetry.semconv.SchemaUrls;
import java.io.File;
import java.io.InvalidObjectException;
import java.io.Serializable;
import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import javax.ejb.EJBException;
import javax.ejb.embeddable.EJBContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.support.ClassPathXmlApplicationContext;
import org.springframework.remoting.rmi.RmiInvocationHandler;
import org.springframework.remoting.rmi.RmiProxyFactoryBean;
import org.springframework.remoting.rmi.RmiServiceExporter;
import org.springframework.remoting.support.RemoteInvocation;
import org.springframework.remoting.support.RemoteInvocationFactory;
import org.springframework.stereotype.Component;
import springrmi.app.SpringRmiGreeter;
import springrmi.app.SpringRmiGreeterImpl;

class SpringRmiTest {

  @RegisterExtension
  static final InstrumentationExtension testing = AgentInstrumentationExtension.create();

  @RegisterExtension static final AutoCleanupExtension cleanup = AutoCleanupExtension.create();

  private static ConfigurableApplicationContext serverAppContext;
  private static ConfigurableApplicationContext clientAppContext;
  private static ConfigurableApplicationContext xmlAppContext;
  private static EJBContainer ejbContainer;

  static int registryPort;

  @Component
  private static class ServerConfig {
    @Bean
    static TestRmiServiceExporter registerRmiExporter() {
      SpringRmiGreeter greeter = new SpringRmiGreeterImpl();

      TestRmiServiceExporter exporter = new TestRmiServiceExporter();
      exporter.setServiceName("springRmiGreeter");
      exporter.setServiceInterface(SpringRmiGreeter.class);
      exporter.setService(greeter);
      exporter.setRegistryPort(registryPort);

      return exporter;
    }
  }

  private static class TestRmiServiceExporter extends RmiServiceExporter {
    @Nullable private RmiInvocationHandler handler;

    @Override
    protected Remote getObjectToExport() {
      RmiInvocationHandler handler = (RmiInvocationHandler) super.getObjectToExport();
      this.handler = handler;
      return handler;
    }

    RmiInvocationHandler getLocalHandler() {
      return requireNonNull(handler);
    }
  }

  @Component
  private static class ClientConfig {
    @Bean
    static RmiProxyFactoryBean rmiProxy() {
      RmiProxyFactoryBean bean = new RmiProxyFactoryBean();
      bean.setServiceInterface(SpringRmiGreeter.class);
      bean.setServiceUrl("rmi://localhost:" + registryPort + "/springRmiGreeter");
      return bean;
    }
  }

  @BeforeAll
  static void beforeAll() throws Exception {
    registryPort = PortUtils.findOpenPort();

    Map<String, Object> map = new HashMap<>();
    map.put(EJBContainer.APP_NAME, "test");
    map.put(EJBContainer.MODULES, new File("build/classes/java/test"));
    ejbContainer = EJBContainer.createEJBContainer(map);
    cleanup.deferAfterAll(ejbContainer);

    Map<String, Object> props = new HashMap<>();
    props.put("spring.jmx.enabled", false);
    props.put("spring.main.web-application-type", "none");

    SpringApplication serverApp = new SpringApplication(ServerConfig.class);
    serverApp.setDefaultProperties(props);
    serverAppContext = serverApp.run();
    cleanup.deferAfterAll(serverAppContext);

    SpringApplication clientApp = new SpringApplication(ClientConfig.class);
    clientApp.setDefaultProperties(props);
    clientAppContext = clientApp.run();
    cleanup.deferAfterAll(clientAppContext);

    xmlAppContext = new ClassPathXmlApplicationContext("spring-rmi.xml");
    cleanup.deferAfterAll(xmlAppContext);
  }

  @SuppressWarnings("ImmutableEnumChecker")
  private enum TestSource {
    RMI(clientAppContext, "spring_rmi", IllegalStateException.class),
    EJB(xmlAppContext, "java_rmi", EJBException.class);

    final ApplicationContext appContext;
    final String serverSystem;
    final Class<? extends Throwable> expectedException;

    TestSource(
        ApplicationContext appContext,
        String serverSystem,
        Class<? extends Throwable> expectedException) {
      this.appContext = appContext;
      this.serverSystem = serverSystem;
      this.expectedException = expectedException;
    }
  }

  @ParameterizedTest(autoCloseArguments = false)
  @EnumSource(TestSource.class)
  void clientCallCreatesSpans(TestSource testSource) throws RemoteException {
    SpringRmiGreeter client = testSource.appContext.getBean(SpringRmiGreeter.class);
    String response = testing.runWithSpan("parent", () -> client.hello("Test Name"));
    assertThat(response).isEqualTo("Hello Test Name");
    testing.waitAndAssertTraces(trace -> {
      List<Consumer<SpanDataAssert>> assertions = new ArrayList<>();
      assertions.add(span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent());
      assertions.add(span ->
          span.hasName("springrmi.app.SpringRmiGreeter/hello")
              .hasKind(SpanKind.CLIENT)
              .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
              .hasParent(trace.getSpan(0))
              .hasAttributesSatisfyingExactly(
                  equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                  equalTo(RPC_METHOD, "springrmi.app.SpringRmiGreeter/hello")));
      if (testSource == TestSource.RMI) {
        assertions.add(span ->
            span.hasName("springrmi.app.SpringRmiGreeter/hello")
                .hasKind(SpanKind.SERVER)
                .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                .hasParent(trace.getSpan(1))
                .hasAttributesSatisfyingExactly(
                    equalTo(RPC_SYSTEM_NAME, testSource.serverSystem),
                    equalTo(RPC_METHOD, "springrmi.app.SpringRmiGreeter/hello")));
      }

      trace.hasSpansSatisfyingExactly(assertions);
    });
    testing.waitAndAssertMetrics(
        "io.opentelemetry.spring-rmi-4.0",
        metric ->
            metric
                .hasName("rpc.client.call.duration")
                .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                .hasUnit("s")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasSumGreaterThan(0)
                        .hasBucketBoundaries(
                            0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05, 0.1,
                            0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                        .hasAttributesSatisfyingExactly(
                            equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                            equalTo(RPC_METHOD, "springrmi.app.SpringRmiGreeter/hello"))));
    if (testSource == TestSource.RMI) {
      testing.waitAndAssertMetrics(
          "io.opentelemetry.spring-rmi-4.0",
          metric ->
              metric
                  .hasName("rpc.server.call.duration")
                  .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                  .hasUnit("s")
                  .hasHistogramPointsSatisfying(point ->
                      point
                          .hasCount(1)
                          .hasSumGreaterThan(0)
                          .hasBucketBoundaries(
                              0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05, 0.1,
                              0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                          .hasAttributesSatisfyingExactly(
                              equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                              equalTo(RPC_METHOD, "springrmi.app.SpringRmiGreeter/hello"))));
    }
  }

  @Test
  void unpropagatedCallCreatesRootServerSpan() {
    SpringRmiGreeter client = clientAppContext.getBean(SpringRmiGreeter.class);
    suppressInstrumentation(() ->
        assertThatCode(() -> assertThat(client.hello("you")).isEqualTo("Hello you"))
            .doesNotThrowAnyException());

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("springrmi.app.SpringRmiGreeter/hello")
                .hasKind(SpanKind.SERVER)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                    equalTo(RPC_METHOD, "springrmi.app.SpringRmiGreeter/hello"))));
  }

  @Test
  void localWrapperCallDoesNotCreateServerSpan() throws Exception {
    RmiInvocationHandler local =
        serverAppContext.getBean(TestRmiServiceExporter.class).getLocalHandler();
    RemoteInvocation invocation =
        new RemoteInvocation("hello", new Class<?>[] {String.class}, new Object[] {"you"});

    assertThat(local.invoke(invocation)).isEqualTo("Hello you");
    assertThat(testing.spans()).isEmpty();
  }

  @Test
  void inheritedAndOverloadedMethodsUseExactInterfaceMethods() throws RemoteException {
    SpringRmiGreeter client = clientAppContext.getBean(SpringRmiGreeter.class);
    List<String> responses =
        testing.runWithSpan(
            "parent",
            () ->
                asList(
                    client.inherited("value"), client.overloaded("value"), client.overloaded(1)));

    assertThat(responses).containsExactly("Inherited value", "String value", "Integer 1");
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                span.hasName("springrmi.app.SpringRmiGreeterParent/inherited")
                    .hasKind(SpanKind.CLIENT)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasParent(trace.getSpan(0)),
            span ->
                span.hasName("springrmi.app.SpringRmiGreeterParent/inherited")
                    .hasKind(SpanKind.SERVER)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasParent(trace.getSpan(1))
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                        equalTo(RPC_METHOD, "springrmi.app.SpringRmiGreeterParent/inherited")),
            span ->
                span.hasName("springrmi.app.SpringRmiGreeterParent/overloaded")
                    .hasKind(SpanKind.CLIENT)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasParent(trace.getSpan(0)),
            span ->
                span.hasName("springrmi.app.SpringRmiGreeterParent/overloaded")
                    .hasKind(SpanKind.SERVER)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasParent(trace.getSpan(3))
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                        equalTo(RPC_METHOD, "springrmi.app.SpringRmiGreeterParent/overloaded")),
            span ->
                span.hasName("springrmi.app.SpringRmiGreeterIntegerOverload/overloaded")
                    .hasKind(SpanKind.CLIENT)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasParent(trace.getSpan(0)),
            span ->
                span.hasName("springrmi.app.SpringRmiGreeterIntegerOverload/overloaded")
                    .hasKind(SpanKind.SERVER)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasParent(trace.getSpan(5))
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                        equalTo(
                            RPC_METHOD,
                            "springrmi.app.SpringRmiGreeterIntegerOverload/overloaded"))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.spring-rmi-4.0",
        metric ->
            metric
                .hasName("rpc.client.call.duration")
                .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                .hasUnit("s")
                .hasHistogramPointsSatisfying(
                    point ->
                        point
                            .hasCount(1)
                            .hasSumGreaterThan(0)
                            .hasBucketBoundaries(
                                0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05,
                                0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                                equalTo(
                                    RPC_METHOD, "springrmi.app.SpringRmiGreeterParent/inherited")),
                    point ->
                        point
                            .hasCount(1)
                            .hasSumGreaterThan(0)
                            .hasBucketBoundaries(
                                0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05,
                                0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                                equalTo(
                                    RPC_METHOD, "springrmi.app.SpringRmiGreeterParent/overloaded")),
                    point ->
                        point
                            .hasCount(1)
                            .hasSumGreaterThan(0)
                            .hasBucketBoundaries(
                                0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05,
                                0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                                equalTo(
                                    RPC_METHOD,
                                    "springrmi.app.SpringRmiGreeterIntegerOverload/overloaded"))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.spring-rmi-4.0",
        metric ->
            metric
                .hasName("rpc.server.call.duration")
                .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                .hasUnit("s")
                .hasHistogramPointsSatisfying(
                    point ->
                        point
                            .hasCount(1)
                            .hasSumGreaterThan(0)
                            .hasBucketBoundaries(
                                0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05,
                                0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                                equalTo(
                                    RPC_METHOD, "springrmi.app.SpringRmiGreeterParent/inherited")),
                    point ->
                        point
                            .hasCount(1)
                            .hasSumGreaterThan(0)
                            .hasBucketBoundaries(
                                0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05,
                                0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                                equalTo(
                                    RPC_METHOD, "springrmi.app.SpringRmiGreeterParent/overloaded")),
                    point ->
                        point
                            .hasCount(1)
                            .hasSumGreaterThan(0)
                            .hasBucketBoundaries(
                                0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05,
                                0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                                equalTo(
                                    RPC_METHOD,
                                    "springrmi.app.SpringRmiGreeterIntegerOverload/overloaded"))));
  }

  @Test
  void localInvocationDuringArgumentDeserializationDoesNotConsumeParent() throws RemoteException {
    LocalInvocationArgument.handler =
        serverAppContext.getBean(TestRmiServiceExporter.class).getLocalHandler();
    cleanup.deferCleanup(() -> LocalInvocationArgument.handler = null);

    SpringRmiGreeter client =
        newRmiClient(invocation ->
            new RemoteInvocation(
                invocation.getMethod().getName(),
                invocation.getMethod().getParameterTypes(),
                new Object[] {new LocalInvocationArgument()}));

    assertThat(client.hello("ignored")).isEqualTo("Hello Inherited Test Name");

    String rpcMethod = "springrmi.app.SpringRmiGreeter/hello";
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName(rpcMethod).hasKind(SpanKind.CLIENT).hasNoParent(),
            span ->
                span.hasName(rpcMethod)
                    .hasKind(SpanKind.SERVER)
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "spring_rmi"), equalTo(RPC_METHOD, rpcMethod))));
    testing.waitAndAssertMetrics(
        "io.opentelemetry.spring-rmi-4.0",
        metric ->
            metric
                .hasName("rpc.server.call.duration")
                .hasUnit("s")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasSumGreaterThan(0)
                        .hasAttributesSatisfyingExactly(
                            equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                            equalTo(RPC_METHOD, rpcMethod))));
  }

  @ParameterizedTest
  @MethodSource("invalidInvocations")
  void unknownMethodsUseFallbackServerSpan(
      String methodName, Class<?>[] parameterTypes, Object[] arguments) {
    SpringRmiGreeter client =
        newRmiClient(ignored -> new RemoteInvocation(methodName, parameterTypes, arguments));

    assertThat(catchThrowable(() -> client.hello("Test Name"))).isNotNull();
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span ->
                span.hasName("springrmi.app.SpringRmiGreeter/hello")
                    .hasKind(SpanKind.CLIENT)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasNoParent(),
            span ->
                span.hasName("spring_rmi")
                    .hasKind(SpanKind.SERVER)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                        equalTo(RPC_METHOD, "_OTHER"),
                        equalTo(
                            RPC_METHOD_ORIGINAL, "springrmi.app.SpringRmiGreeter/" + methodName),
                        equalTo(ERROR_TYPE, NoSuchMethodException.class.getName()))));
  }

  private static SpringRmiGreeter newRmiClient(RemoteInvocationFactory invocationFactory) {
    RmiProxyFactoryBean proxyFactory = ClientConfig.rmiProxy();
    proxyFactory.setRemoteInvocationFactory(invocationFactory);
    proxyFactory.afterPropertiesSet();
    return (SpringRmiGreeter) proxyFactory.getObject();
  }

  private static final class LocalInvocationArgument implements Serializable {
    private static final long serialVersionUID = 1L;
    @Nullable private static volatile RmiInvocationHandler handler;

    private Object readResolve() throws InvalidObjectException {
      try {
        return requireNonNull(handler)
            .invoke(
                new RemoteInvocation(
                    "inherited", new Class<?>[] {String.class}, new Object[] {"Test Name"}));
      } catch (ReflectiveOperationException | RemoteException e) {
        InvalidObjectException exception = new InvalidObjectException("Local invocation failed");
        exception.initCause(e);
        throw exception;
      }
    }
  }

  private static Stream<Arguments> invalidInvocations() {
    return Stream.of(
        Arguments.of("unknown", new Class<?>[] {String.class}, new Object[] {"value"}),
        Arguments.of("hello", new Class<?>[] {Integer.class}, new Object[] {1}));
  }

  @ParameterizedTest(autoCloseArguments = false)
  @EnumSource(TestSource.class)
  void throwsException(TestSource testSource) {
    SpringRmiGreeter client = testSource.appContext.getBean(SpringRmiGreeter.class);
    Throwable error = catchThrowable(() -> testing.runWithSpan("parent", client::exceptional));
    assertThat(error).isInstanceOf(testSource.expectedException);
    testing.waitAndAssertTraces(trace -> {
      List<Consumer<SpanDataAssert>> assertions = new ArrayList<>();
      assertions.add(span ->
          span.hasName("parent")
              .hasKind(SpanKind.INTERNAL)
              .hasStatus(StatusData.error())
              .hasNoParent()
              .hasEventsSatisfyingExactly(event ->
                  event
                      .hasName("exception")
                      .hasAttributesSatisfyingExactly(
                          equalTo(EXCEPTION_TYPE, error.getClass().getCanonicalName()),
                          equalTo(EXCEPTION_MESSAGE, error.getMessage()),
                          satisfies(EXCEPTION_STACKTRACE, val -> val.isInstanceOf(String.class)))));
      assertions.add(span ->
          span.hasName("springrmi.app.SpringRmiGreeter/exceptional")
              .hasKind(SpanKind.CLIENT)
              .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
              .hasStatus(StatusData.error())
              .hasParent(trace.getSpan(0))
              .hasEventsSatisfyingExactly(event ->
                  event
                      .hasName("exception")
                      .hasAttributesSatisfyingExactly(
                          equalTo(EXCEPTION_TYPE, error.getClass().getCanonicalName()),
                          equalTo(EXCEPTION_MESSAGE, error.getMessage()),
                          satisfies(EXCEPTION_STACKTRACE, val -> val.isInstanceOf(String.class))))
              .hasAttributesSatisfyingExactly(
                  equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                  equalTo(RPC_METHOD, "springrmi.app.SpringRmiGreeter/exceptional"),
                  equalTo(ERROR_TYPE, error.getClass().getName())));
      if (testSource == TestSource.RMI) {
        assertions.add(span ->
            span.hasName("springrmi.app.SpringRmiGreeter/exceptional")
                .hasKind(SpanKind.SERVER)
                .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                .hasParent(trace.getSpan(1))
                .hasStatus(StatusData.error())
                .hasEventsSatisfyingExactly(event ->
                    event
                        .hasName("exception")
                        .hasAttributesSatisfyingExactly(
                            equalTo(EXCEPTION_TYPE, error.getClass().getCanonicalName()),
                            equalTo(EXCEPTION_MESSAGE, error.getMessage()),
                            satisfies(EXCEPTION_STACKTRACE, val -> val.isInstanceOf(String.class))))
                .hasAttributesSatisfyingExactly(
                    equalTo(RPC_SYSTEM_NAME, testSource.serverSystem),
                    equalTo(RPC_METHOD, "springrmi.app.SpringRmiGreeter/exceptional"),
                    equalTo(ERROR_TYPE, error.getClass().getName())));
      }

      trace.hasSpansSatisfyingExactly(assertions);
    });
    testing.waitAndAssertMetrics(
        "io.opentelemetry.spring-rmi-4.0",
        metric ->
            metric
                .hasName("rpc.client.call.duration")
                .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                .hasUnit("s")
                .hasHistogramPointsSatisfying(point ->
                    point
                        .hasCount(1)
                        .hasSumGreaterThan(0)
                        .hasBucketBoundaries(
                            0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05, 0.1,
                            0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                        .hasAttributesSatisfyingExactly(
                            equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                            equalTo(RPC_METHOD, "springrmi.app.SpringRmiGreeter/exceptional"),
                            equalTo(ERROR_TYPE, error.getClass().getName()))));
    if (testSource == TestSource.RMI) {
      testing.waitAndAssertMetrics(
          "io.opentelemetry.spring-rmi-4.0",
          metric ->
              metric
                  .hasName("rpc.server.call.duration")
                  .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                  .hasUnit("s")
                  .hasHistogramPointsSatisfying(point ->
                      point
                          .hasCount(1)
                          .hasSumGreaterThan(0)
                          .hasBucketBoundaries(
                              0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05, 0.1,
                              0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                          .hasAttributesSatisfyingExactly(
                              equalTo(RPC_SYSTEM_NAME, "spring_rmi"),
                              equalTo(RPC_METHOD, "springrmi.app.SpringRmiGreeter/exceptional"),
                              equalTo(ERROR_TYPE, error.getClass().getName()))));
    }
  }
}
