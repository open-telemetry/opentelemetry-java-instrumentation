/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.thrift.v0_13.internal;

import static java.util.Collections.emptyMap;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.context.propagation.TextMapGetter;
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
  private final ContextPropagators propagators;
  private boolean isOneway;
  @Nullable private String serviceName;
  @Nullable private String methodName;
  @Nullable private ThriftRequest serverRequest;
  @Nullable private Context serverContext;
  @Nullable private Scope currentScope;
  private int structDepth;

  public ServerInProtocolDecorator(
      TProtocol protocol,
      @Nullable String serviceName,
      Instrumenter<ThriftRequest, ThriftResponse> instrumenter,
      ContextPropagators propagators) {
    super(protocol);
    this.protocol = protocol;
    this.serviceName = serviceName;
    this.instrumenter = instrumenter;
    this.propagators = propagators;
  }

  @Override
  public TMessage readMessageBegin() throws TException {
    TMessage message = super.readMessageBegin();
    this.methodName = message.name;
    this.isOneway = message.type == TMessageType.ONEWAY;
    structDepth = 0;
    return message;
  }

  @Override
  public TStruct readStructBegin() throws TException {
    TStruct struct = super.readStructBegin();
    structDepth++;
    return struct;
  }

  @Override
  public void readStructEnd() throws TException {
    try {
      super.readStructEnd();
    } finally {
      structDepth--;
    }
  }

  @Override
  public TField readFieldBegin() throws TException {
    // ignore context propagation fields when the span has already been started
    if (serverRequest != null) {
      return readNextField();
    }

    TField field = super.readFieldBegin();
    // start span when context propagation field is read, if the message doesn't include context
    // propagation field, span will be started in readMessageEnd()
    if (isContextPropagationField(field)) {
      Map<String, String> headers = ContextPropagationUtil.readHeaders(protocol);
      super.readFieldEnd();
      startSpan(headers);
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
    if (serverContext == null) {
      startSpan(emptyMap());
      if (serverContext == null) {
        return;
      }
    }
    currentScope = serverContext.makeCurrent();
    methodName = null;
    structDepth = 0;
  }

  private void startSpan(Map<String, String> headers) {
    ThriftRequest request = new ThriftRequest(methodName, serviceName, getSocket());
    Context parentContext = Context.current();
    if (!instrumenter.shouldStart(parentContext, request)) {
      return;
    }

    Context extracted =
        propagators.getTextMapPropagator().extract(parentContext, headers, MapGetter.INSTANCE);
    serverRequest = request;
    serverContext = instrumenter.start(extracted, request);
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
    if (currentScope != null) {
      currentScope.close();
    }
    currentScope = null;
  }

  public void endSpan(@Nullable Throwable throwable, boolean failed) {
    if (serverContext == null || serverRequest == null) {
      return;
    }
    instrumenter.end(
        serverContext, serverRequest, failed ? ThriftResponse.FAILED : null, throwable);
    // Avoid duplicate end invocations from exceptions in asynchronous workflows
    serverContext = null;
    serverRequest = null;
  }

  private boolean isContextPropagationField(TField field) {
    return structDepth == 1
        && field.id == ContextPropagationUtil.TRACE_CONTEXT_FIELD_ID
        && field.type == TType.MAP;
  }

  public void setServiceName(String serviceName) {
    this.serviceName = serviceName;
  }

  public boolean isOneway() {
    return isOneway;
  }

  /**
   * This class is internal and is hence not for public use. Its APIs are unstable and can change at
   * any time.
   */
  public static class Factory implements TProtocolFactory {

    private final TProtocolFactory protocolFactory;
    private final Instrumenter<ThriftRequest, ThriftResponse> instrumenter;
    private final ContextPropagators propagators;

    public Factory(
        TProtocolFactory protocolFactory,
        Instrumenter<ThriftRequest, ThriftResponse> instrumenter,
        ContextPropagators propagators) {
      this.protocolFactory = protocolFactory;
      this.instrumenter = instrumenter;
      this.propagators = propagators;
    }

    @Override
    public TProtocol getProtocol(TTransport transport) {
      TProtocol protocol = protocolFactory.getProtocol(transport);
      return new ServerInProtocolDecorator(protocol, null, instrumenter, propagators);
    }
  }

  private enum MapGetter implements TextMapGetter<Map<String, String>> {
    INSTANCE;

    @Override
    public Iterable<String> keys(Map<String, String> headers) {
      return headers.keySet();
    }

    @Override
    @Nullable
    public String get(@Nullable Map<String, String> headers, String key) {
      return headers == null ? null : headers.get(key);
    }
  }
}
