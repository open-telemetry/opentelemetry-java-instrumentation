/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.thrift.v0_13;

import static java.util.Collections.emptyList;
import static java.util.logging.Level.FINE;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.context.propagation.ContextPropagators;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.instrumentation.thrift.v0_13.ThriftRequest;
import io.opentelemetry.instrumentation.thrift.v0_13.ThriftResponse;
import io.opentelemetry.instrumentation.thrift.v0_13.internal.ServerInProtocolDecorator;
import io.opentelemetry.instrumentation.thrift.v0_13.internal.ServerOutProtocolDecorator;
import io.opentelemetry.instrumentation.thrift.v0_13.internal.ThriftInstrumenterFactory;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;
import org.apache.thrift.protocol.TProtocol;
import org.apache.thrift.server.AbstractNonblockingServer.AsyncFrameBuffer;

public final class ThriftSingletons {

  private static final Logger logger = Logger.getLogger(ThriftSingletons.class.getName());
  // The frame buffer owns both protocols. Their memory-backed transports do not retain it.
  private static final VirtualField<AsyncFrameBuffer, ServerInProtocolDecorator> INPUT_DECORATOR =
      VirtualField.find(AsyncFrameBuffer.class, ServerInProtocolDecorator.class);
  private static final VirtualField<AsyncFrameBuffer, ServerOutProtocolDecorator> OUTPUT_DECORATOR =
      VirtualField.find(AsyncFrameBuffer.class, ServerOutProtocolDecorator.class);
  private static final Instrumenter<ThriftRequest, ThriftResponse> clientInstrumenter =
      ThriftInstrumenterFactory.createClientInstrumenter(
          GlobalOpenTelemetry.get(), UnaryOperator.identity(), emptyList(), emptyList());
  private static final Instrumenter<ThriftRequest, ThriftResponse> serverInstrumenter =
      ThriftInstrumenterFactory.createServerInstrumenter(
          GlobalOpenTelemetry.get(), UnaryOperator.identity(), emptyList(), emptyList());
  private static final ContextPropagators propagators = GlobalOpenTelemetry.get().getPropagators();
  private static final ClassValue<String> serviceNames =
      new ClassValue<String>() {
        @Override
        protected String computeValue(Class<?> type) {
          for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            Class<?> service = current.getEnclosingClass();
            if (service == null) {
              continue;
            }
            try {
              // Generated processors declare Processor<I extends Iface> or
              // AsyncProcessor<I extends AsyncIface>; the bound identifies the service.
              for (TypeVariable<?> parameter : current.getTypeParameters()) {
                for (Type bound : parameter.getBounds()) {
                  if (bound instanceof Class<?>) {
                    Class<?> iface = (Class<?>) bound;
                    // Both the processor and its bound interface must belong to the same service.
                    if (iface.isInterface()
                        && iface.getEnclosingClass() == service
                        && ("Iface".equals(iface.getSimpleName())
                            || "AsyncIface".equals(iface.getSimpleName()))) {
                      return service.getName();
                    }
                  }
                }
              }
            } catch (Throwable t) {
              logger.log(
                  FINE, "Failed to inspect Thrift service name from " + current.getName(), t);
            }
          }
          return "";
        }
      };

  public static String getServerServiceName(Object processor, Object iface) {
    String serviceName = serviceNames.get(processor.getClass());
    if (!serviceName.isEmpty()) {
      return serviceName;
    }
    return iface.getClass().getName();
  }

  public static Instrumenter<ThriftRequest, ThriftResponse> clientInstrumenter() {
    return clientInstrumenter;
  }

  public static Instrumenter<ThriftRequest, ThriftResponse> serverInstrumenter() {
    return serverInstrumenter;
  }

  public static ContextPropagators propagators() {
    return propagators;
  }

  static ServerInProtocolDecorator getInputProtocolDecorator(
      AsyncFrameBuffer frameBuffer, TProtocol protocol) {
    ServerInProtocolDecorator decorator = INPUT_DECORATOR.get(frameBuffer);
    if (decorator == null) {
      decorator =
          new ServerInProtocolDecorator(protocol, null, serverInstrumenter(), propagators());
      INPUT_DECORATOR.set(frameBuffer, decorator);
    }
    return decorator;
  }

  static ServerOutProtocolDecorator getOutputProtocolDecorator(
      AsyncFrameBuffer frameBuffer, TProtocol protocol) {
    ServerOutProtocolDecorator decorator = OUTPUT_DECORATOR.get(frameBuffer);
    if (decorator == null) {
      decorator = new ServerOutProtocolDecorator(protocol);
      OUTPUT_DECORATOR.set(frameBuffer, decorator);
    }
    return decorator;
  }

  private ThriftSingletons() {}
}
