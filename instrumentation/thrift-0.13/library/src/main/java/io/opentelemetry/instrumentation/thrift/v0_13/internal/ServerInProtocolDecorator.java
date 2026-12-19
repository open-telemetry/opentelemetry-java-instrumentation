/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.thrift.v0_13.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.thrift.v0_13.ThriftRequest;
import io.opentelemetry.instrumentation.thrift.v0_13.ThriftResponse;
import java.net.Socket;
import java.util.Map;
import javax.annotation.Nullable;
import org.apache.thrift.TException;
import org.apache.thrift.protocol.TField;
import org.apache.thrift.protocol.TMessage;
import org.apache.thrift.protocol.TMessageType;
import org.apache.thrift.protocol.TProtocol;
import org.apache.thrift.protocol.TProtocolDecorator;
import org.apache.thrift.protocol.TProtocolFactory;
import org.apache.thrift.protocol.TProtocolUtil;
import org.apache.thrift.protocol.TStruct;
import org.apache.thrift.protocol.TType;
import org.apache.thrift.transport.TTransport;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class ServerInProtocolDecorator extends TProtocolDecorator {

  private final TProtocol protocol;
  private final Instrumenter<ThriftRequest, ThriftResponse> instrumenter;
  private final State state;

  public ServerInProtocolDecorator(
      TProtocol protocol,
      @Nullable String serviceName,
      Instrumenter<ThriftRequest, ThriftResponse> instrumenter) {
    this(protocol, instrumenter, new State());
    state.serviceName = serviceName;
  }

  public ServerInProtocolDecorator(
      TProtocol protocol, Instrumenter<ThriftRequest, ThriftResponse> instrumenter, State state) {
    super(protocol);
    this.protocol = protocol;
    this.instrumenter = instrumenter;
    this.state = state;
  }

  @Override
  public TMessage readMessageBegin() throws TException {
    TMessage message = super.readMessageBegin();
    state.methodName = message.name;
    state.isOneway = message.type == TMessageType.ONEWAY;
    state.structDepth = 0;
    return message;
  }

  @Override
  public TStruct readStructBegin() throws TException {
    TStruct struct = super.readStructBegin();
    state.structDepth++;
    return struct;
  }

  @Override
  public void readStructEnd() throws TException {
    try {
      super.readStructEnd();
    } finally {
      state.structDepth--;
    }
  }

  @Override
  public TField readFieldBegin() throws TException {
    // ignore context propagation fields when the span has already been started
    if (state.currentRequest != null) {
      return readNextField();
    }

    TField field = super.readFieldBegin();
    // start span when context propagation field is read, if the message doesn't include context
    // propagation field, span will be started in readMessageEnd()
    if (isContextPropagationField(field)) {
      Map<String, String> headers = ContextPropagationUtil.readHeaders(protocol);
      super.readFieldEnd();

      ThriftRequest request =
          new ThriftRequest(state.methodName, state.serviceName, getSocket(), headers);
      Context parentContext = Context.current();
      if (!instrumenter.shouldStart(parentContext, request)) {
        return readNextField();
      }
      state.currentRequest = request;
      state.currentContext = instrumenter.start(parentContext, request);

      return readNextField();
    }
    return field;
  }

  private TField readNextField() throws TException {
    TField field = super.readFieldBegin();
    // skip over context propagation fields
    while (isContextPropagationField(field)) {
      TProtocolUtil.skip(this, field.type);
      super.readFieldEnd();
      field = super.readFieldBegin();
    }
    return field;
  }

  @Override
  public void readMessageEnd() throws TException {
    super.readMessageEnd();
    // message didn't include context propagation field
    if (state.currentContext == null) {
      ThriftRequest request = new ThriftRequest(state.methodName, state.serviceName, getSocket());
      Context parentContext = Context.current();
      if (!instrumenter.shouldStart(parentContext, request)) {
        return;
      }
      state.currentRequest = request;
      state.currentContext = instrumenter.start(parentContext, request);
    }
    state.currentScope = state.currentContext.makeCurrent();
    state.methodName = null;
    state.structDepth = 0;
  }

  @Nullable
  private Socket getSocket() {
    Socket socket = SocketAccessor.getSocket(super.getTransport());
    if (socket == null) {
      // for non-blocking server, the socket may not be available through super.getTransport()
      socket = SocketAccessor.getSocket(ServerCallContext.getTransport());
    }
    return socket;
  }

  public void closeScope() {
    if (state.currentScope != null) {
      state.currentScope.close();
    }
    state.currentScope = null;
  }

  public void endSpan(@Nullable Throwable throwable, boolean failed) {
    if (state.currentContext == null || state.currentRequest == null) {
      return;
    }
    instrumenter.end(
        state.currentContext,
        state.currentRequest,
        failed ? ThriftResponse.FAILED : null,
        throwable);
    // Avoid duplicate end invocations from exceptions in asynchronous workflows
    state.currentContext = null;
    state.currentRequest = null;
  }

  private boolean isContextPropagationField(TField field) {
    return state.structDepth == 1
        && field.id == ContextPropagationUtil.TRACE_CONTEXT_FIELD_ID
        && field.type == TType.MAP;
  }

  public void setServiceName(String serviceName) {
    state.serviceName = serviceName;
  }

  public boolean isOneway() {
    return state.isOneway;
  }

  /**
   * Shared protocol state that does not retain the decorated protocol.
   *
   * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
   * at any time.
   */
  public static final class State {
    private boolean isOneway;
    @Nullable private String serviceName;
    @Nullable private String methodName;
    @Nullable private ThriftRequest currentRequest;
    @Nullable private Context currentContext;
    @Nullable private Scope currentScope;
    private int structDepth;
  }

  /**
   * This class is internal and is hence not for public use. Its APIs are unstable and can change at
   * any time.
   */
  public static class Factory implements TProtocolFactory {

    private final TProtocolFactory protocolFactory;
    private final Instrumenter<ThriftRequest, ThriftResponse> instrumenter;

    public Factory(
        TProtocolFactory protocolFactory,
        Instrumenter<ThriftRequest, ThriftResponse> instrumenter) {
      this.protocolFactory = protocolFactory;
      this.instrumenter = instrumenter;
    }

    @Override
    public TProtocol getProtocol(TTransport transport) {
      TProtocol protocol = protocolFactory.getProtocol(transport);
      return new ServerInProtocolDecorator(protocol, null, instrumenter);
    }
  }
}
