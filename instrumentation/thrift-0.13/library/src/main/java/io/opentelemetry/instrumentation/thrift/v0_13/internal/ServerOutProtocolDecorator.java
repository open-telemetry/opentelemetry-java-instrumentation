/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.thrift.v0_13.internal;

import org.apache.thrift.TException;
import org.apache.thrift.protocol.TMessage;
import org.apache.thrift.protocol.TMessageType;
import org.apache.thrift.protocol.TProtocol;
import org.apache.thrift.protocol.TProtocolDecorator;
import org.apache.thrift.protocol.TProtocolFactory;
import org.apache.thrift.transport.TTransport;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class ServerOutProtocolDecorator extends TProtocolDecorator {

  private final State state;

  public ServerOutProtocolDecorator(TProtocol protocol) {
    this(protocol, new State());
  }

  public ServerOutProtocolDecorator(TProtocol protocol, State state) {
    super(protocol);
    this.state = state;
  }

  public void resetExceptionState() {
    state.hasException = false;
  }

  @Override
  public void writeMessageBegin(TMessage message) throws TException {
    if (message.type == TMessageType.EXCEPTION) {
      state.hasException = true;
    }
    super.writeMessageBegin(message);
  }

  public boolean hasException() {
    return state.hasException;
  }

  /**
   * Shared protocol state that does not retain the decorated protocol.
   *
   * <p>This class is internal and is hence not for public use. Its APIs are unstable and can change
   * at any time.
   */
  public static final class State {
    private boolean hasException;
  }

  /**
   * This class is internal and is hence not for public use. Its APIs are unstable and can change at
   * any time.
   */
  public static class Factory implements TProtocolFactory {

    private final TProtocolFactory protocolFactory;

    public Factory(TProtocolFactory protocolFactory) {
      this.protocolFactory = protocolFactory;
    }

    @Override
    public TProtocol getProtocol(TTransport transport) {
      TProtocol protocol = protocolFactory.getProtocol(transport);
      return new ServerOutProtocolDecorator(protocol);
    }
  }
}
