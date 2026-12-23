/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.servlet.common;

import static io.opentelemetry.instrumentation.api.semconv.http.HttpServerRouteSource.SERVER;
import static io.opentelemetry.instrumentation.api.semconv.http.HttpServerRouteSource.SERVER_FILTER;
import static io.opentelemetry.instrumentation.servlet.common.internal.ServletRequestBodyExtractor.SPAN_BODY_ATTRIBUTE;
import static io.opentelemetry.instrumentation.servlet.common.internal.ServletRequestBodyExtractor.extractRequestBody;
import static io.opentelemetry.semconv.incubating.UserIncubatingAttributes.USER_NAME;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.LocalRootSpan;
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerRoute;
import io.opentelemetry.instrumentation.servlet.common.internal.BodyCaptureConfig;
import io.opentelemetry.instrumentation.servlet.common.internal.BodyCaptureHelper;
import io.opentelemetry.instrumentation.servlet.common.internal.ServletAccessor;
import io.opentelemetry.instrumentation.servlet.common.internal.ServletAdditionalAttributesExtractor;
import io.opentelemetry.instrumentation.servlet.common.internal.ServletRequestBodyExtractor;
import io.opentelemetry.instrumentation.servlet.common.internal.ServletRequestContext;
import io.opentelemetry.instrumentation.servlet.common.internal.ServletRequestParametersExtractor;
import io.opentelemetry.instrumentation.servlet.common.internal.ServletResponseContext;
import io.opentelemetry.javaagent.bootstrap.internal.AgentCommonConfig;
import io.opentelemetry.javaagent.bootstrap.servlet.AppServerBridge;
import io.opentelemetry.javaagent.bootstrap.servlet.MappingResolver;
import io.opentelemetry.javaagent.bootstrap.servlet.ServletAsyncContext;
import io.opentelemetry.javaagent.bootstrap.servlet.ServletContextPath;
import java.security.Principal;
import java.util.function.Function;
import javax.annotation.Nullable;

public abstract class BaseServletHelper<REQUEST, RESPONSE> {
  private static final ServletConfig servletConfig = ServletConfig.get();

  protected final Instrumenter<ServletRequestContext<REQUEST>, ServletResponseContext<RESPONSE>>
      instrumenter;
  protected final ServletAccessor<REQUEST, RESPONSE> accessor;
  private final ServletSpanNameProvider<REQUEST> spanNameProvider;
  private final Function<REQUEST, String> contextPathExtractor;
  @Nullable private final ServletRequestParametersExtractor<REQUEST, RESPONSE> parameterExtractor;

  protected BaseServletHelper(
      Instrumenter<ServletRequestContext<REQUEST>, ServletResponseContext<RESPONSE>> instrumenter,
      ServletAccessor<REQUEST, RESPONSE> accessor) {
    this.instrumenter = instrumenter;
    this.accessor = accessor;
    this.spanNameProvider = new ServletSpanNameProvider<>(accessor);
    this.contextPathExtractor = accessor::getRequestContextPath;
    IncludeExclude requestParameters = servletConfig.getRequestParameters();
    this.parameterExtractor =
        requestParameters != null
            ? new ServletRequestParametersExtractor<>(accessor, requestParameters)
            : null;
  }

  public boolean shouldStart(Context parentContext, ServletRequestContext<REQUEST> requestContext) {
    return instrumenter.shouldStart(parentContext, requestContext);
  }

  public Context start(Context parentContext, ServletRequestContext<REQUEST> requestContext) {
    Context context = instrumenter.start(parentContext, requestContext);

    REQUEST request = requestContext.request();
    addTraceIdRequestAttributes(request, context);

    context = addServletContextPath(context, request);
    context = addAsyncContext(context);

    attachServerContext(context, request);

    return context;
  }

  private void addTraceIdRequestAttributes(REQUEST request, Context context) {
    if (!servletConfig.getTraceIdRequestAttributeEnabled()) {
      return;
    }

    SpanContext spanContext = Span.fromContext(context).getSpanContext();
    accessor.setRequestAttribute(request, "trace_id", spanContext.getTraceId());
    accessor.setRequestAttribute(request, "span_id", spanContext.getSpanId());
  }

  private void addRequestAttributes(REQUEST request, Context context) {
    addTraceIdRequestAttributes(request, context);

    // Ordering rule: the body capture marker must be set before the request is wrapped by the
    // servlet advice, which only wraps marked requests. This runs from updateContext(), which the
    // advice calls on every servlet/filter entry before wrapping, including when the server span
    // is owned by the application server (Tomcat, Jetty 12) and thus not marked by the extractor.
    BodyCaptureConfig bodyCaptureConfig = servletConfig.getRequestBodyCaptureConfig();
    String contentType = accessor.getRequestHeader(request, "Content-Type");
    String contentEncoding = accessor.getRequestHeader(request, "Content-Encoding");
    if (ServletRequestBodyExtractor.shouldMarkRequestForBodyCapture(
        bodyCaptureConfig, contentType, contentEncoding)) {
      accessor.setRequestAttribute(request, BodyCaptureHelper.REQUEST_BODY_MARKER_ATTRIBUTE, true);
    }
  }

  protected Context addServletContextPath(Context context, REQUEST request) {
    return ServletContextPath.init(context, contextPathExtractor, request);
  }

  protected Context addAsyncContext(Context context) {
    return ServletAsyncContext.init(context);
  }

  @Nullable
  public Context getServerContext(REQUEST request) {
    Object context = accessor.getRequestAttribute(request, ServletHelper.CONTEXT_ATTRIBUTE);
    return context instanceof Context ? (Context) context : null;
  }

  private void attachServerContext(Context context, REQUEST request) {
    accessor.setRequestAttribute(request, ServletHelper.CONTEXT_ATTRIBUTE, context);
  }

  public void recordException(Context context, Throwable throwable) {
    AppServerBridge.recordException(context, throwable);
  }

  public Context updateContext(
      Context context, REQUEST request, MappingResolver mappingResolver, boolean servlet) {
    Context result = addServletContextPath(context, request);
    result = addAsyncContext(result);

    if (mappingResolver != null) {
      HttpServerRoute.update(
          result, servlet ? SERVER : SERVER_FILTER, spanNameProvider, mappingResolver, request);
    }

    addRequestAttributes(request, context);

    return result;
  }

  /**
   * Capture servlet specific span attributes when SERVER span is not created by servlet
   * instrumentation.
   */
  public void captureServletAttributes(Context context, REQUEST request) {
    if (!AppServerBridge.captureServletAttributes(context)) {
      return;
    }
    Span serverSpan = LocalRootSpan.fromContextOrNull(context);
    if (serverSpan == null) {
      return;
    }

    captureRequestParameters(serverSpan, request);
    captureUserName(serverSpan, request);
    // When the request is handled asynchronously, the body can still be read after the servlet has
    // returned: it is added when the span ends, and not here. For other requests it is added now,
    // as the request might be recycled before the span ends.
    if (!isRequestBodyExtractedOnEnd(context)) {
      captureRequestBody(serverSpan, request);
    }
  }

  /**
   * Whether the request body is extracted when the server span ends: either by the async listener
   * of the servlet instrumentation, which is only registered when the response is known, or by the
   * app server instrumentation.
   */
  private static boolean isRequestBodyExtractedOnEnd(Context context) {
    return ServletAsyncContext.isAsyncListenerAttached(context)
        && (ServletAsyncContext.getAsyncListenerResponse(context) != null
            || AppServerBridge.isRequestBodyExtractedOnEnd(context));
  }

  private void captureRequestBody(Span serverSpan, REQUEST request) {
    // here we assume that when request body is present, then it should be captured as attribute
    String body = extractRequestBody(accessor, request);
    if (body != null) {
      serverSpan.setAttribute(SPAN_BODY_ATTRIBUTE, body);
    }
  }

  /**
   * Capture servlet request parameters as span attributes when SERVER span is not created by
   * servlet instrumentation.
   *
   * <p>When SERVER span is created by servlet instrumentation we register {@link
   * ServletRequestParametersExtractor} as an attribute extractor. When SERVER span is not created
   * by servlet instrumentation we call this method on exit from the last servlet or filter.
   */
  private void captureRequestParameters(Span serverSpan, REQUEST request) {
    if (parameterExtractor == null) {
      return;
    }

    parameterExtractor.setAttributes(request, serverSpan::setAttribute);
  }

  /**
   * Capture {@code user.name} as a span attribute when SERVER span is not created by servlet
   * instrumentation.
   *
   * <p>When SERVER span is created by servlet instrumentation we register {@link
   * ServletAdditionalAttributesExtractor} as an attribute extractor. When SERVER span is not
   * created by servlet instrumentation we call this method on exit from the last servlet or filter.
   */
  private void captureUserName(Span serverSpan, REQUEST request) {
    if (!AgentCommonConfig.get().getUserConfig().isNameEnabled()) {
      return;
    }

    Principal principal = accessor.getRequestUserPrincipal(request);
    if (principal != null) {
      serverSpan.setAttribute(USER_NAME, principal.getName());
    }
  }

  /*
  Given request already has a context associated with it.
  As there should not be nested spans of kind SERVER, we should NOT create a new span here.

  But it may happen that there is no span in current Context or it is from a different trace.
  E.g. in case of async servlet request processing we create span for incoming request in one thread,
  but actual request continues processing happens in another thread.
  Depending on servlet container implementation, this processing may again arrive into this method.
  E.g. Jetty handles async requests in a way that calls HttpServlet.service method twice.

  In this case we have to put the span from the request into current context before continuing.
  */
  public boolean needsRescoping(Context currentContext, Context attachedContext) {
    return !sameTrace(Span.fromContext(currentContext), Span.fromContext(attachedContext));
  }

  private static boolean sameTrace(Span oneSpan, Span otherSpan) {
    return oneSpan.getSpanContext().getTraceId().equals(otherSpan.getSpanContext().getTraceId());
  }

  public int captureRequestBodyMaxSize() {
    return servletConfig.getRequestBodyCaptureConfig().getMaxSize();
  }
}
