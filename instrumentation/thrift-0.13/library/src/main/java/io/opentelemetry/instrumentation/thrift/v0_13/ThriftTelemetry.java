/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.thrift.v0_13;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.thrift.v0_13.internal.AsyncMethodCallbackUtil;
import io.opentelemetry.instrumentation.thrift.v0_13.internal.ClientCallContext;
import io.opentelemetry.instrumentation.thrift.v0_13.internal.ClientProtocolDecorator;
import io.opentelemetry.instrumentation.thrift.v0_13.internal.ServerAsyncProcessorDecorator;
import io.opentelemetry.instrumentation.thrift.v0_13.internal.ServerInProtocolDecorator;
import io.opentelemetry.instrumentation.thrift.v0_13.internal.ServerOutProtocolDecorator;
import io.opentelemetry.instrumentation.thrift.v0_13.internal.ServerProcessorDecorator;
import io.opentelemetry.instrumentation.thrift.v0_13.internal.SocketAccessor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.apache.thrift.AsyncProcessFunction;
import org.apache.thrift.AsyncProcessorUtil;
import org.apache.thrift.TBaseAsyncProcessor;
import org.apache.thrift.TProcessor;
import org.apache.thrift.TServiceClient;
import org.apache.thrift.async.AsyncMethodCallback;
import org.apache.thrift.async.TAsyncClient;
import org.apache.thrift.protocol.TProtocol;
import org.apache.thrift.protocol.TProtocolFactory;

/** Entrypoint for instrumenting Thrift. */
public final class ThriftTelemetry {

  private final Instrumenter<ThriftRequest, ThriftResponse> serverInstrumenter;
  private final Instrumenter<ThriftRequest, ThriftResponse> clientInstrumenter;
  private final ContextPropagators propagators;

  /** Returns a new instance configured with the given {@link OpenTelemetry} instance. */
  public static ThriftTelemetry create(OpenTelemetry openTelemetry) {
    return builder(openTelemetry).build();
  }

  /** Returns a builder configured with the given {@link OpenTelemetry} instance. */
  public static ThriftTelemetryBuilder builder(OpenTelemetry openTelemetry) {
    return new ThriftTelemetryBuilder(openTelemetry);
  }

  ThriftTelemetry(
      Instrumenter<ThriftRequest, ThriftResponse> serverInstrumenter,
      Instrumenter<ThriftRequest, ThriftResponse> clientInstrumenter,
      ContextPropagators propagators) {
    this.serverInstrumenter = serverInstrumenter;
    this.clientInstrumenter = clientInstrumenter;
    this.propagators = propagators;
  }

  /**
   * Returns a {@link TProcessor} that instruments Thrift server requests.
   *
   * <p>{@code rpcMethodPrefix} is combined with the method name as {@code prefix/method} for server
   * span names and the {@code rpc.method} attribute on server spans and duration metrics. Use the
   * generated service class name, such as {@code CustomService.class.getName()}, to match client
   * telemetry.
   */
  public TProcessor instrument(TProcessor delegate, String rpcMethodPrefix) {
    if (delegate instanceof TBaseAsyncProcessor) {
      TBaseAsyncProcessor<?> asyncProcessor = (TBaseAsyncProcessor<?>) delegate;
      Map<String, AsyncProcessFunction<?, ?, ?, ?>> processMap =
          AsyncProcessorUtil.getProcessMap(asyncProcessor);
      Map<String, AsyncProcessFunction<?, ?, ?, ?>> copy = new HashMap<>(processMap);
      for (Map.Entry<String, AsyncProcessFunction<?, ?, ?, ?>> entry : copy.entrySet()) {
        processMap.put(entry.getKey(), AsyncMethodCallbackUtil.wrap(entry.getValue()));
      }
      return new ServerAsyncProcessorDecorator(asyncProcessor, rpcMethodPrefix);
    }
    return new ServerProcessorDecorator(delegate, rpcMethodPrefix, serverInstrumenter, propagators);
  }

  /** Returns a {@link TProtocol} that instruments Thrift client requests. */
  public TProtocol instrument(TProtocol delegate) {
    return new ClientProtocolDecorator(delegate, propagators);
  }

  /**
   * Returns a client implementing the supplied interface with telemetry for requests made through
   * the provided {@link TServiceClient}.
   */
  public <T> T instrument(TServiceClient client, Class<T> clientInterface) {
    if (!clientInterface.isInterface()) {
      throw new IllegalArgumentException(
          "Supplied class must be an interface, but was " + clientInterface.getName());
    }
    if (!clientInterface.isInstance(client)) {
      throw new IllegalArgumentException(
          "Client must implement "
              + clientInterface.getName()
              + ", but was "
              + client.getClass().getName());
    }
    return clientInterface.cast(
        Proxy.newProxyInstance(
            client.getClass().getClassLoader(),
            new Class<?>[] {clientInterface},
            (proxy, method, args) -> {
              if (method.getDeclaringClass() == Object.class) {
                return method.invoke(client, args);
              }
              Throwable error = null;
              ClientCallContext clientContext =
                  ClientCallContext.start(
                      clientInstrumenter,
                      method.getName(),
                      clientInterface,
                      SocketAccessor.getSocket(client.getInputProtocol().getTransport()));
              try {
                return method.invoke(client, args);
              } catch (InvocationTargetException e) {
                error = e.getCause();
                throw error;
              } catch (Throwable t) {
                error = t;
                throw t;
              } finally {
                clientContext.close();
                clientContext.endSpan(error);
              }
            }));
  }

  /**
   * Returns a client implementing the supplied interface with telemetry for requests made through
   * the provided {@link TAsyncClient}.
   */
  public <T> T instrument(TAsyncClient client, Class<T> clientInterface) {
    if (!clientInterface.isInterface()) {
      throw new IllegalArgumentException(
          "Supplied class must be an interface, but was " + clientInterface.getName());
    }
    if (!clientInterface.isInstance(client)) {
      throw new IllegalArgumentException(
          "Client must implement "
              + clientInterface.getName()
              + ", but was "
              + client.getClass().getName());
    }
    return clientInterface.cast(
        Proxy.newProxyInstance(
            client.getClass().getClassLoader(),
            new Class<?>[] {clientInterface},
            (proxy, method, args) -> {
              if (method.getDeclaringClass() == Object.class) {
                return method.invoke(client, args);
              }
              Throwable error = null;
              boolean hasAsyncCallback = false;
              ClientCallContext clientContext =
                  ClientCallContext.start(
                      clientInstrumenter,
                      method.getName(),
                      clientInterface,
                      null,
                      SocketAccessor.getSocketAddress(client));
              try {
                if (args.length > 0 && args[args.length - 1] instanceof AsyncMethodCallback) {
                  AsyncMethodCallback<?> callback = (AsyncMethodCallback<?>) args[args.length - 1];
                  args[args.length - 1] = AsyncMethodCallbackUtil.wrap(callback, clientContext);
                  hasAsyncCallback = true;
                }
                return method.invoke(client, args);
              } catch (InvocationTargetException e) {
                error = e.getCause();
                throw error;
              } catch (Throwable t) {
                error = t;
                throw t;
              } finally {
                clientContext.close();
                if (error != null || !hasAsyncCallback) {
                  clientContext.endSpan(error);
                }
              }
            }));
  }

  /**
   * Returns a {@link TProtocolFactory} that instruments incoming protocol for Thrift server
   * requests.
   */
  public TProtocolFactory instrumentServerInProtocolFactory(TProtocolFactory delegate) {
    return new ServerInProtocolDecorator.Factory(delegate, serverInstrumenter, propagators);
  }

  /**
   * Returns a {@link TProtocolFactory} that instruments outgoing protocol for Thrift server
   * requests.
   */
  public TProtocolFactory instrumentServerOutProtocolFactory(TProtocolFactory delegate) {
    return new ServerOutProtocolDecorator.Factory(delegate);
  }

  /** Returns a {@link TProtocolFactory} that instruments Thrift client requests. */
  public TProtocolFactory instrumentClientProtocolFactory(TProtocolFactory delegate) {
    return new ClientProtocolDecorator.Factory(delegate, propagators);
  }
}
