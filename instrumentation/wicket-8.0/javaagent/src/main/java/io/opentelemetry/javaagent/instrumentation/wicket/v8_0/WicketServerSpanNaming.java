/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.wicket.v8_0;

import static io.opentelemetry.instrumentation.api.semconv.http.HttpServerRouteSource.CONTROLLER;

import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerRoute;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.servlet.ServletContextPath;
import javax.annotation.Nullable;
import org.apache.wicket.core.request.handler.IPageClassRequestHandler;
import org.apache.wicket.request.IRequestHandler;
import org.apache.wicket.request.IRequestHandlerDelegate;
import org.apache.wicket.request.cycle.RequestCycle;
import org.apache.wicket.request.handler.resource.ResourceReferenceRequestHandler;

public class WicketServerSpanNaming {

  private static final VirtualField<IRequestHandler, String> MOUNT =
      VirtualField.find(IRequestHandler.class, String.class, "wicketMount");

  public static void setMount(IRequestHandler handler, String[] mountSegments) {
    MOUNT.set(handler, String.join("/", mountSegments));
  }

  public static void update(IRequestHandler handler) {
    IRequestHandler mountOwner = handler;
    String mount = MOUNT.get(mountOwner);
    while (mount == null && mountOwner instanceof IRequestHandlerDelegate) {
      mountOwner = ((IRequestHandlerDelegate) mountOwner).getDelegateHandler();
      mount = MOUNT.get(mountOwner);
    }
    if (mount != null) {
      MOUNT.set(mountOwner, null);
      HttpServerRoute.update(Context.current(), CONTROLLER, WicketServerSpanNaming::prepend, mount);
    } else {
      HttpServerRoute.update(
          Context.current(), CONTROLLER, WicketServerSpanNaming::fallback, handler);
    }
  }

  @Nullable
  private static String fallback(Context context, @Nullable IRequestHandler handler) {
    if (handler instanceof IPageClassRequestHandler) {
      return prepend(context, ((IPageClassRequestHandler) handler).getPageClass().getName());
    }
    if (handler instanceof ResourceReferenceRequestHandler) {
      return prepend(
          context,
          ((ResourceReferenceRequestHandler) handler).getResourceReference().getClass().getName());
    }
    return null;
  }

  @Nullable
  private static String prepend(Context context, @Nullable String route) {
    if (route == null) {
      return null;
    }
    String filterPath = RequestCycle.get().getRequest().getFilterPath();
    return ServletContextPath.prepend(context, filterPath + "/" + route);
  }

  private WicketServerSpanNaming() {}
}
