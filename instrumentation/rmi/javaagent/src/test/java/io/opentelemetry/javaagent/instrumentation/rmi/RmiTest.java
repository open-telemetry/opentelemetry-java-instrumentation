/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.rmi;

import static io.opentelemetry.api.impl.InstrumentationUtil.suppressInstrumentation;
import static io.opentelemetry.instrumentation.testing.util.InstrumentationScopeAssertions.hasScopeSchemaUrl;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.assertThat;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.equalTo;
import static io.opentelemetry.sdk.testing.assertj.OpenTelemetryAssertions.satisfies;
import static io.opentelemetry.semconv.ErrorAttributes.ERROR_TYPE;
import static io.opentelemetry.semconv.ExceptionAttributes.EXCEPTION_MESSAGE;
import static io.opentelemetry.semconv.ExceptionAttributes.EXCEPTION_STACKTRACE;
import static io.opentelemetry.semconv.ExceptionAttributes.EXCEPTION_TYPE;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD;
import static io.opentelemetry.semconv.RpcAttributes.RPC_SYSTEM_NAME;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.util.Throwables.getStackTrace;
import static org.awaitility.Awaitility.await;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.TraceFlags;
import io.opentelemetry.api.trace.TraceState;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.test.utils.PortUtils;
import io.opentelemetry.instrumentation.testing.internal.AutoCleanupExtension;
import io.opentelemetry.instrumentation.testing.junit.AgentInstrumentationExtension;
import io.opentelemetry.semconv.SchemaUrls;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.rmi.NotBoundException;
import java.rmi.Remote;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.util.Arrays;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import rmi.app.ChildValue;
import rmi.app.Greeter;
import rmi.app.NumericGreeter;
import rmi.app.ParentGreeter;
import rmi.app.Server;

class RmiTest {

  @RegisterExtension
  private static final AgentInstrumentationExtension testing =
      AgentInstrumentationExtension.create();

  @RegisterExtension static final AutoCleanupExtension autoCleanup = AutoCleanupExtension.create();

  private static Registry serverRegistry;
  private static Registry clientRegistry;

  @BeforeAll
  static void setUp() throws Exception {
    int registryPort = PortUtils.findOpenPort();
    serverRegistry = LocateRegistry.createRegistry(registryPort);
    clientRegistry = LocateRegistry.getRegistry("localhost", registryPort);
    autoCleanup.deferAfterAll(() -> UnicastRemoteObject.unexportObject(serverRegistry, true));
  }

  @Test
  void clientCallCreatesSpans() throws Exception {
    Server server = new Server();
    serverRegistry.rebind(Server.RMI_ID, server);
    autoCleanup.deferCleanup(() -> serverRegistry.unbind(Server.RMI_ID));

    String response =
        testing.runWithSpan(
            "parent",
            () -> {
              Greeter client = (Greeter) clientRegistry.lookup(Server.RMI_ID);
              return client.hello("you");
            });

    assertThat(response).contains("Hello you");

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                span.hasName("rmi.app.Greeter/hello")
                    .hasKind(SpanKind.CLIENT)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "java_rmi"),
                        equalTo(RPC_METHOD, "rmi.app.Greeter/hello")),
            span ->
                span.hasName("rmi.app.Greeter/hello")
                    .hasKind(SpanKind.SERVER)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasParent(trace.getSpan(1))
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "java_rmi"),
                        equalTo(RPC_METHOD, "rmi.app.Greeter/hello"))));

    assertDurationMetrics("rmi.app.Greeter/hello", "rmi.app.Greeter/hello", null);
  }

  @Test
  void skeletonCallCreatesSpansAndDurationMetrics() throws RemoteException {
    LegacyEchoService service = new LegacyEchoService();
    Echo client = (Echo) UnicastRemoteObject.exportObject(service, 0);
    autoCleanup.deferCleanup(() -> UnicastRemoteObject.unexportObject(service, true));

    assertThat(client).isInstanceOf(LegacyEchoService_Stub.class);
    assertThat(client.echo("hello")).isEqualTo("hello");
    assertThat(service.dispatchedBySkeleton).isTrue();

    String rpcMethod = Echo.class.getName() + "/echo";
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName(rpcMethod).hasKind(SpanKind.CLIENT).hasNoParent(),
            span -> span.hasName(rpcMethod).hasKind(SpanKind.SERVER).hasParent(trace.getSpan(0))));
    assertDurationMetrics(rpcMethod, rpcMethod, null);
  }

  @ParameterizedTest
  @CsvSource({"false, false", "false, true", "true, false", "true, true"})
  void localCallDuringUnmarshallingDoesNotClaimParent(boolean legacy, boolean sameTarget)
      throws RemoteException {
    LegacyEchoService legacyService = legacy ? new LegacyEchoService() : null;
    EchoService service = legacyService == null ? new EchoService() : legacyService;
    Echo client = (Echo) UnicastRemoteObject.exportObject(service, 0);
    autoCleanup.deferCleanup(() -> UnicastRemoteObject.unexportObject(service, true));
    LocalCallArgument.service = sameTarget ? service : new EchoService();
    autoCleanup.deferCleanup(() -> LocalCallArgument.service = null);

    if (legacyService == null) {
      assertThat(Proxy.isProxyClass(client.getClass())).isTrue();
    } else {
      assertThat(client).isInstanceOf(LegacyEchoService_Stub.class);
    }
    assertThat(client.echo(new LocalCallArgument())).isEqualTo("called during unmarshalling");
    if (legacyService != null) {
      assertThat(legacyService.dispatchedBySkeleton).isTrue();
    }

    String rpcMethod = Echo.class.getName() + "/echo";
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName(rpcMethod).hasKind(SpanKind.CLIENT).hasNoParent(),
            span -> span.hasName(rpcMethod).hasKind(SpanKind.SERVER).hasParent(trace.getSpan(0))));
    assertDurationMetrics(rpcMethod, rpcMethod, null);
  }

  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void failedDispatchDoesNotParentNextCall(boolean legacy) throws RemoteException {
    LegacyEchoService legacyService = legacy ? new LegacyEchoService() : null;
    EchoService service = legacyService == null ? new EchoService() : legacyService;
    Echo client = (Echo) UnicastRemoteObject.exportObject(service, 0);
    autoCleanup.deferCleanup(() -> UnicastRemoteObject.unexportObject(service, true));

    if (legacyService == null) {
      assertThat(Proxy.isProxyClass(client.getClass())).isTrue();
    } else {
      assertThat(client).isInstanceOf(LegacyEchoService_Stub.class);
    }

    assertThat(
            catchThrowableOfType(
                IllegalStateException.class, () -> client.echo(new RejectedArgument())))
        .hasMessage("argument rejected before dispatch");
    if (legacyService != null) {
      assertThat(legacyService.dispatchedBySkeleton).isTrue();
    }

    // The server returns the unmarshalling failure without closing the connection.
    // Suppress the next client span so no new parent is sent on that connection.
    suppressInstrumentation(() ->
        assertThatCode(() -> assertThat(client.echo("next")).isEqualTo("next"))
            .doesNotThrowAnyException());

    testing.waitAndAssertTraces(
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName(Echo.class.getName() + "/echo")
                    .hasKind(SpanKind.CLIENT)
                    .hasNoParent()),
        trace ->
            trace.hasSpansSatisfyingExactly(span ->
                span.hasName(Echo.class.getName() + "/echo")
                    .hasKind(SpanKind.SERVER)
                    .hasNoParent()));
  }

  @Test
  void unpropagatedCallCreatesRootServerSpan() throws Exception {
    Server server = new Server();
    autoCleanup.deferCleanup(() -> UnicastRemoteObject.unexportObject(server, true));
    serverRegistry.rebind(Server.RMI_ID, server);
    autoCleanup.deferCleanup(() -> serverRegistry.unbind(Server.RMI_ID));

    // The remote lookup also exercises the registry and DGC registration for the returned stub.
    Greeter client = (Greeter) clientRegistry.lookup(Server.RMI_ID);
    suppressInstrumentation(() ->
        assertThatCode(() -> assertThat(client.hello("you")).isEqualTo("Hello you"))
            .doesNotThrowAnyException());

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(span ->
            span.hasName("rmi.app.Greeter/hello")
                .hasKind(SpanKind.SERVER)
                .hasNoParent()
                .hasAttributesSatisfyingExactly(
                    equalTo(RPC_SYSTEM_NAME, "java_rmi"),
                    equalTo(RPC_METHOD, "rmi.app.Greeter/hello"))));
    assertDurationMetric("rpc.server.call.duration", "rmi.app.Greeter/hello", null);
  }

  @Test
  void localCallDoesNotCreateServerSpan() throws Exception {
    Server server = new Server();
    autoCleanup.deferCleanup(() -> UnicastRemoteObject.unexportObject(server, true));

    assertThat(server.hello("you")).isEqualTo("Hello you");
    assertThat(testing.spans()).isEmpty();
  }

  @Test
  void unpropagatedCallUsesAmbientServerContext() throws Exception {
    AmbientGreeter client = bindAmbientGreeter();
    suppressInstrumentation(() ->
        assertThatCode(
                () -> assertThat(client.call(new AmbientCall(false)).serverValue).isEqualTo("local"))
            .doesNotThrowAnyException());
    await()
        .untilAsserted(() ->
            assertThat(testing.spans())
                .satisfiesExactly(span ->
                    assertThat(span)
                        .hasKind(SpanKind.SERVER)
                        .hasTraceId(AmbientCall.PARENT.getTraceId())
                        .hasParentSpanId(AmbientCall.PARENT.getSpanId())));
  }

  @ParameterizedTest
  @EnumSource(ParentSelection.class)
  void serverParentSelectionUsesInvocationContext(ParentSelection selection) throws Exception {
    AmbientGreeter client = bindAmbientGreeter();
    AmbientCall call = new AmbientCall(selection == ParentSelection.SUPPRESSED_SERVER);
    assertThat(client.call(call).serverValue).isEqualTo("local");
    testing.waitAndAssertTraces(trace -> {
      if (selection == ParentSelection.SUPPRESSED_SERVER) {
        trace.hasSpansSatisfyingExactly(span -> span.hasKind(SpanKind.CLIENT).hasNoParent());
      } else {
        trace.hasSpansSatisfyingExactly(
            span -> span.hasKind(SpanKind.CLIENT).hasNoParent(),
            span -> span.hasKind(SpanKind.SERVER).hasParent(trace.getSpan(0)));
      }
    });
  }

  enum ParentSelection {
    PROPAGATED,
    SUPPRESSED_SERVER
  }

  private static AmbientGreeter bindAmbientGreeter() throws RemoteException, NotBoundException {
    AmbientGreeter service = new AmbientService();
    UnicastRemoteObject.exportObject(service, 0);
    autoCleanup.deferCleanup(() -> UnicastRemoteObject.unexportObject(service, true));
    serverRegistry.rebind("ambient", service);
    autoCleanup.deferCleanup(() -> serverRegistry.unbind("ambient"));
    return (AmbientGreeter) clientRegistry.lookup("ambient");
  }

  public interface AmbientGreeter extends Remote {
    AmbientCall call(AmbientCall call) throws RemoteException;
  }

  public static final class AmbientService implements AmbientGreeter {
    @Override
    public AmbientCall call(AmbientCall call) {
      call.serverValue = Context.current().get(AmbientCall.KEY);
      return call;
    }
  }

  public static final class AmbientCall implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final ContextKey<String> KEY = ContextKey.named("rmi-test");
    private static final SpanContext PARENT =
        SpanContext.create(
            "12345678901234567890123456789012",
            "1234567890123456",
            TraceFlags.getSampled(),
            TraceState.getDefault());

    private final boolean suppressServer;
    private boolean reply;
    private String serverValue;
    private transient Scope ambientScope;

    private AmbientCall(boolean suppressServer) {
      this.suppressServer = suppressServer;
    }

    private void readObject(ObjectInputStream input) throws IOException, ClassNotFoundException {
      input.defaultReadObject();
      if (reply) {
        return;
      }
      Context[] base = {Context.current()};
      if (suppressServer) {
        suppressInstrumentation(() -> base[0] = Context.current());
      }
      ambientScope = base[0].with(Span.wrap(PARENT)).with(KEY, "local").makeCurrent();
    }

    private void writeObject(ObjectOutputStream output) throws IOException {
      // The reply is written after the server span has closed its scope.
      if (ambientScope != null) {
        ambientScope.close();
        reply = true;
      }
      output.defaultWriteObject();
    }
  }

  @Test
  @SuppressWarnings("ReturnValueIgnored")
  void serverBuiltinMethods() throws RemoteException {
    Server server = new Server();
    serverRegistry.rebind(Server.RMI_ID, server);
    autoCleanup.deferCleanup(() -> serverRegistry.unbind(Server.RMI_ID));

    server.equals(new Server());
    server.getRef();
    server.hashCode();
    server.toString();
    server.getClass();

    assertThat(testing.spans()).isEmpty();
  }

  @Test
  void serviceThrownException() throws RemoteException {
    Server server = new Server();
    serverRegistry.rebind(Server.RMI_ID, server);
    autoCleanup.deferCleanup(() -> serverRegistry.unbind(Server.RMI_ID));

    IllegalStateException thrown =
        catchThrowableOfType(
            IllegalStateException.class,
            () ->
                testing.runWithSpan(
                    "parent",
                    () -> {
                      Greeter client = (Greeter) clientRegistry.lookup(Server.RMI_ID);
                      client.exceptional();
                    }));

    assertThat(thrown).isNotNull();

    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                span.hasName("rmi.app.Greeter/exceptional")
                    .hasKind(SpanKind.CLIENT)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasParent(trace.getSpan(0))
                    .hasEventsSatisfyingExactly(event ->
                        event
                            .hasName("exception")
                            .hasAttributesSatisfyingExactly(
                                equalTo(EXCEPTION_TYPE, thrown.getClass().getCanonicalName()),
                                equalTo(EXCEPTION_MESSAGE, thrown.getMessage()),
                                equalTo(EXCEPTION_STACKTRACE, getStackTrace(thrown))))
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "java_rmi"),
                        equalTo(RPC_METHOD, "rmi.app.Greeter/exceptional"),
                        equalTo(ERROR_TYPE, thrown.getClass().getName())),
            span ->
                span.hasName("rmi.app.Greeter/exceptional")
                    .hasKind(SpanKind.SERVER)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasEventsSatisfyingExactly(event ->
                        event
                            .hasName("exception")
                            .hasAttributesSatisfyingExactly(
                                equalTo(EXCEPTION_TYPE, thrown.getClass().getCanonicalName()),
                                equalTo(EXCEPTION_MESSAGE, thrown.getMessage()),
                                satisfies(EXCEPTION_STACKTRACE, val -> val.isNotNull())))
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "java_rmi"),
                        equalTo(RPC_METHOD, "rmi.app.Greeter/exceptional"),
                        equalTo(ERROR_TYPE, thrown.getClass().getName()))));

    assertDurationMetrics(
        "rmi.app.Greeter/exceptional", "rmi.app.Greeter/exceptional", thrown.getClass().getName());
  }

  @ParameterizedTest
  @MethodSource("remoteMethods")
  void remoteInterfaceIdentity(
      Method method, Object argument, Object expectedResponse, String remoteService)
      throws Exception {
    Server server = new Server.Child();
    autoCleanup.deferCleanup(() -> UnicastRemoteObject.unexportObject(server, true));
    serverRegistry.rebind(Server.RMI_ID, server);
    autoCleanup.deferCleanup(() -> serverRegistry.unbind(Server.RMI_ID));

    Object response =
        testing.runWithSpan(
            "parent",
            () -> {
              Remote client = clientRegistry.lookup(Server.RMI_ID);
              return method.getParameterCount() == 0
                  ? method.invoke(client)
                  : method.invoke(client, argument);
            });
    assertThat(response).isEqualTo(expectedResponse);

    String methodName = method.getName();
    String clientService = method.getDeclaringClass().getName();
    String rpcMethod = remoteService == null ? null : remoteService + "/" + methodName;
    testing.waitAndAssertTraces(trace ->
        trace.hasSpansSatisfyingExactly(
            span -> span.hasName("parent").hasKind(SpanKind.INTERNAL).hasNoParent(),
            span ->
                span.hasName(clientService + "/" + methodName)
                    .hasKind(SpanKind.CLIENT)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasParent(trace.getSpan(0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "java_rmi"),
                        equalTo(RPC_METHOD, clientService + "/" + methodName)),
            span ->
                span.hasName((rpcMethod == null ? "java_rmi" : rpcMethod))
                    .hasKind(SpanKind.SERVER)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasAttributesSatisfyingExactly(
                        equalTo(RPC_SYSTEM_NAME, "java_rmi"), equalTo(RPC_METHOD, rpcMethod))));

    assertDurationMetrics(clientService + "/" + methodName, rpcMethod, null);
  }

  private static void assertDurationMetrics(
      String clientMethod, String serverMethod, String errorType) {
    assertDurationMetric("rpc.client.call.duration", clientMethod, errorType);
    assertDurationMetric("rpc.server.call.duration", serverMethod, errorType);
  }

  private static void assertDurationMetric(String metricName, String rpcMethod, String errorType) {
    testing.waitAndAssertMetrics(
        "io.opentelemetry.rmi",
        metricName,
        metrics ->
            metrics.satisfiesExactly(metric ->
                assertThat(metric)
                    .hasName(metricName)
                    .satisfies(hasScopeSchemaUrl(SchemaUrls.V1_45_0))
                    .hasUnit("s")
                    .hasHistogramPointsSatisfying(point ->
                        point
                            .hasCount(1)
                            .hasBucketBoundaries(
                                0.0001, 0.00025, 0.0005, 0.001, 0.0025, 0.005, 0.01, 0.025, 0.05,
                                0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0, 60.0)
                            .hasAttributesSatisfyingExactly(
                                equalTo(RPC_SYSTEM_NAME, "java_rmi"),
                                equalTo(RPC_METHOD, rpcMethod),
                                equalTo(ERROR_TYPE, errorType)))));
  }

  private static Stream<Arguments> remoteMethods() throws NoSuchMethodException {
    Stream<Arguments> childValueMethods =
        Arrays.stream(ChildValue.class.getDeclaredMethods())
            .map(method -> Arguments.of(method, null, "value", ChildValue.class.getName()));
    return Stream.concat(
        childValueMethods,
        Stream.of(
            Arguments.of(
                Greeter.class.getMethod("inherited", String.class),
                "you",
                "Hello you",
                ParentGreeter.class.getName()),
            Arguments.of(
                NumericGreeter.class.getMethod("hello", int.class),
                42,
                "Hello 42",
                NumericGreeter.class.getName()),
            Arguments.of(
                ParentGreeter.class.getMethod("covariant", String.class),
                "you",
                "Hello you",
                ParentGreeter.class.getName()),
            Arguments.of(ParentGreeter.class.getMethod("number", int.class), 42, 42, null),
            Arguments.of(NumericGreeter.class.getMethod("number", int.class), 42, 42, null),
            Arguments.of(
                Greeter.class.getMethod("shared", String.class), "you", "Hello you", null)));
  }

  public interface Echo extends Remote {
    Object echo(Object argument) throws RemoteException;
  }

  static class EchoService implements Echo {
    @Override
    public Object echo(Object argument) {
      return argument;
    }

    public String localCall() {
      return "called during unmarshalling";
    }
  }

  private static final class LocalCallArgument implements Serializable {
    private static final long serialVersionUID = 1L;
    @Nullable private static volatile EchoService service;

    private Object readResolve() {
      return requireNonNull(service).localCall();
    }
  }

  private static final class RejectedArgument implements Serializable {
    private static final long serialVersionUID = 1L;

    private Object readResolve() {
      throw new IllegalStateException("argument rejected before dispatch");
    }
  }
}
