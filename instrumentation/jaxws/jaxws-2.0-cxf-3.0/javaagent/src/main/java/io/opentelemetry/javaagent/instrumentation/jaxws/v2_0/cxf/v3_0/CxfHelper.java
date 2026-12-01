/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jaxws.v2_0.cxf.v3_0;

import static io.opentelemetry.javaagent.instrumentation.jaxws.v2_0.cxf.v3_0.CxfSingletons.instrumenter;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import org.apache.cxf.interceptor.Fault;
import org.apache.cxf.message.Exchange;
import org.apache.cxf.message.Message;

class CxfHelper {
  private static final String REQUEST_KEY = CxfHelper.class.getName() + ".Request";
  private static final String CONTEXT_KEY = CxfHelper.class.getName() + ".Context";
  private static final String SCOPE_KEY = CxfHelper.class.getName() + ".Scope";

  static void start(Message message) {
    Context parentContext = Context.current();

    CxfRequest request = new CxfRequest(message);

    CxfServerSpanNaming.updateServerSpanName(parentContext, request);

    if (!instrumenter().shouldStart(parentContext, request)) {
      return;
    }

    Exchange exchange = message.getExchange();
    exchange.put(REQUEST_KEY, request);
    Context context = instrumenter().start(parentContext, request);
    Scope scope = null;
    try {
      exchange.put(CONTEXT_KEY, context);
      scope = context.makeCurrent();
      exchange.put(SCOPE_KEY, scope);
    } catch (Throwable t) {
      if (scope != null) {
        scope.close();
      }
      instrumenter().end(context, request, null, t);
      throw t;
    }
  }

  static void end(Message message) {
    Exchange exchange = message.getExchange();
    Scope scope = (Scope) exchange.remove(SCOPE_KEY);
    if (scope == null) {
      return;
    }
    scope.close();

    CxfRequest request = (CxfRequest) exchange.remove(REQUEST_KEY);
    Context context = (Context) exchange.remove(CONTEXT_KEY);

    Throwable throwable = message.getContent(Exception.class);
    if (throwable instanceof Fault && throwable.getCause() != null) {
      throwable = throwable.getCause();
    }
    instrumenter().end(context, request, null, throwable);
  }

  private CxfHelper() {}
}
