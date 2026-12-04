/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.spring.webmvc.v6_0;

import static io.opentelemetry.instrumentation.api.semconv.http.HttpServerRouteSource.CONTROLLER;
import static java.util.Objects.requireNonNull;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerRoute;
import jakarta.servlet.AsyncContext;
import jakarta.servlet.AsyncEvent;
import jakarta.servlet.AsyncListener;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nullable;
import org.springframework.core.Ordered;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.function.HandlerFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;

final class WebMvcTelemetryProducingFilter extends OncePerRequestFilter implements Ordered {

  private final Instrumenter<HttpServletRequest, HttpServletResponse> instrumenter;
  private final HttpRouteSupport httpRouteSupport = new HttpRouteSupport();

  WebMvcTelemetryProducingFilter(
      Instrumenter<HttpServletRequest, HttpServletResponse> instrumenter) {
    this.instrumenter = instrumenter;
  }

  @Override
  public void afterPropertiesSet() {
    // don't do anything, in particular do not call initFilterBean()
  }

  @Override
  protected void initFilterBean() {
    // FilterConfig must be non-null at this point
    httpRouteSupport.onFilterInit(requireNonNull(getFilterConfig()));
  }

  @Override
  public void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {

    Context parentContext = Context.current();
    if (!instrumenter.shouldStart(parentContext, request)) {
      filterChain.doFilter(request, response);
      return;
    }

    boolean requestPreflight =
        request.getDispatcherType() == DispatcherType.REQUEST
            && CorsUtils.isPreFlightRequest(request);
    Context context = instrumenter.start(parentContext, request);
    AsyncAwareHttpServletRequest asyncAwareRequest =
        new AsyncAwareHttpServletRequest(request, response, context, requestPreflight);
    Throwable error = null;
    try (Scope ignored =
        context.with(WebMvcRouteInterceptor.SERVER_CONTEXT, context).makeCurrent()) {
      filterChain.doFilter(asyncAwareRequest, response);
    } catch (Throwable t) {
      error = t;
      throw t;
    } finally {
      if (requestPreflight) {
        HttpServerRoute.update(context, CONTROLLER, asyncAwareRequest.getFunctionalRoute());
      }
      HttpServerRoute.update(context, CONTROLLER, httpRouteSupport::getHttpRoute, request);
      if (error != null || asyncAwareRequest.isNotAsync()) {
        instrumenter.end(context, request, response, error);
      }
    }
  }

  @Override
  public void destroy() {}

  @Override
  public int getOrder() {
    // Run after all HIGHEST_PRECEDENCE items
    return Ordered.HIGHEST_PRECEDENCE + 1;
  }

  private class AsyncAwareHttpServletRequest extends HttpServletRequestWrapper {
    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private final Context context;
    private final boolean requestPreflight;
    private final AtomicBoolean listenerAttached = new AtomicBoolean();
    @Nullable private Object matchingHandler;
    @Nullable private Object matchingPattern;
    @Nullable private Object functionalHandler;
    @Nullable private Object functionalPattern;

    AsyncAwareHttpServletRequest(
        HttpServletRequest request,
        HttpServletResponse response,
        Context context,
        boolean requestPreflight) {
      super(request);
      this.request = request;
      this.response = response;
      this.context = context;
      this.requestPreflight = requestPreflight;
    }

    @Override
    public void setAttribute(String name, Object value) {
      super.setAttribute(name, value);
      if (!requestPreflight) {
        return;
      }
      if (HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE.equals(name)) {
        matchingHandler = value;
      } else if (HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE.equals(name)) {
        matchingPattern = value;
      } else if (RouterFunctions.REQUEST_ATTRIBUTE.equals(name) && value instanceof ServerRequest) {
        ServerRequest serverRequest = (ServerRequest) value;
        if (serverRequest.servletRequest().getDispatcherType() == DispatcherType.REQUEST) {
          functionalHandler = matchingHandler;
          functionalPattern = matchingPattern;
        }
        matchingHandler = null;
        matchingPattern = null;
      }
    }

    @Override
    public void removeAttribute(String name) {
      super.removeAttribute(name);
      if (requestPreflight) {
        if (HandlerMapping.BEST_MATCHING_HANDLER_ATTRIBUTE.equals(name)) {
          matchingHandler = null;
        } else if (HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE.equals(name)) {
          matchingPattern = null;
        }
      }
    }

    @Nullable
    String getFunctionalRoute() {
      if (functionalHandler instanceof HandlerFunction<?> && functionalPattern instanceof String) {
        return HttpRouteSupport.prependContextPath(request, (String) functionalPattern);
      }
      return null;
    }

    @Override
    public AsyncContext startAsync() {
      AsyncContext asyncContext = super.startAsync();
      attachListener(asyncContext);
      return asyncContext;
    }

    @Override
    public AsyncContext startAsync(ServletRequest servletRequest, ServletResponse servletResponse) {
      AsyncContext asyncContext = super.startAsync(servletRequest, servletResponse);
      attachListener(asyncContext);
      return asyncContext;
    }

    private void attachListener(AsyncContext asyncContext) {
      if (!listenerAttached.compareAndSet(false, true)) {
        return;
      }

      asyncContext.addListener(
          new AsyncRequestCompletionListener(request, response, context), request, response);
    }

    boolean isNotAsync() {
      return !listenerAttached.get();
    }
  }

  private class AsyncRequestCompletionListener implements AsyncListener {
    private final HttpServletRequest request;
    private final HttpServletResponse response;
    private final Context context;
    private final AtomicBoolean responseHandled = new AtomicBoolean();

    AsyncRequestCompletionListener(
        HttpServletRequest request, HttpServletResponse response, Context context) {
      this.request = request;
      this.response = response;
      this.context = context;
    }

    @Override
    public void onComplete(AsyncEvent asyncEvent) {
      if (responseHandled.compareAndSet(false, true)) {
        instrumenter.end(context, request, response, null);
      }
    }

    @Override
    public void onTimeout(AsyncEvent asyncEvent) {
      if (responseHandled.compareAndSet(false, true)) {
        instrumenter.end(context, request, response, null);
      }
    }

    @Override
    public void onError(AsyncEvent asyncEvent) {
      if (responseHandled.compareAndSet(false, true)) {
        instrumenter.end(context, request, response, asyncEvent.getThrowable());
      }
    }

    @Override
    public void onStartAsync(AsyncEvent asyncEvent) {
      asyncEvent
          .getAsyncContext()
          .addListener(this, asyncEvent.getSuppliedRequest(), asyncEvent.getSuppliedResponse());
    }
  }
}
