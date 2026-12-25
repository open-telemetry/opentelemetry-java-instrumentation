/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.vaadin.v14_2;

import com.vaadin.flow.router.HasUrlParameter;
import com.vaadin.flow.router.NavigationState;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerRoute;
import io.opentelemetry.instrumentation.api.semconv.http.HttpServerRouteSource;
import io.opentelemetry.instrumentation.api.util.VirtualField;
import io.opentelemetry.javaagent.bootstrap.servlet.ServletContextPath;
import io.opentelemetry.javaagent.tooling.muzzle.NoMuzzle;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import javax.annotation.Nullable;

final class VaadinRoute {
  static final String ROUTE_TARGET = "com.vaadin.flow.router.internal.RouteTarget";
  static final String NAVIGATION_ROUTE_TARGET =
      "com.vaadin.flow.router.internal.NavigationRouteTarget";

  @Nullable private static final Class<?> ROUTE_TARGET_TYPE = findRouteTargetType();

  @Nullable
  private static final MethodHandle GET_ROUTE_TARGET = findGetRouteTarget(NavigationState.class);

  @Nullable
  private static final MethodHandle GET_MATCHED_ROUTE_TARGET = findGetMatchedRouteTarget();

  @Nullable private static final VirtualField<Object, String> TEMPLATE = findTemplateField();

  static void register(Object target, String template) {
    // Flow creates a distinct target for each alias, even when they share a view class.
    if (TEMPLATE != null) {
      TEMPLATE.set(target, template);
    }
  }

  static void recoverTemplate(Object match, Map<String, ?> routes) throws Throwable {
    if (GET_MATCHED_ROUTE_TARGET == null || TEMPLATE == null) {
      return;
    }
    Object target = GET_MATCHED_ROUTE_TARGET.invoke(match);
    if (target == null || TEMPLATE.get(target) != null) {
      return;
    }
    // Restored route targets have no virtual field value. The snapshot shares each target
    // instance between the resolver and the template map, including a distinct target per alias.
    for (Map.Entry<String, ?> route : routes.entrySet()) {
      if (route.getValue() == target) {
        TEMPLATE.set(target, route.getKey());
        return;
      }
    }
  }

  static void update(NavigationState state) throws Throwable {
    String template = getRouteTemplate(state);
    if (template != null) {
      Context context = Context.current();
      HttpServerRoute.update(
          context,
          HttpServerRouteSource.NESTED_CONTROLLER,
          ServletContextPath.prepend(context, "/" + template));
    }
  }

  @Nullable
  private static String getRouteTemplate(NavigationState state) throws Throwable {
    if (ROUTE_TARGET_TYPE == null) {
      // The legacy resolver stores the matched registration (including aliases) separately
      // from URL parameters. With RouteTarget, getResolvedPath() is the concrete URL instead.
      if (HasUrlParameter.class.isAssignableFrom(state.getNavigationTarget())) {
        return null;
      }
      return state.getResolvedPath();
    }
    if (GET_ROUTE_TARGET != null && TEMPLATE != null) {
      Object target = GET_ROUTE_TARGET.invoke(state);
      return target == null ? null : TEMPLATE.get(target);
    }
    return null;
  }

  @Nullable
  private static Class<?> findRouteTargetType() {
    try {
      return Class.forName(ROUTE_TARGET, false, NavigationState.class.getClassLoader());
    } catch (ClassNotFoundException ignored) {
      // Older Flow versions do not have route templates.
      return null;
    }
  }

  @Nullable
  private static MethodHandle findGetRouteTarget(Class<?> receiver) {
    if (ROUTE_TARGET_TYPE == null) {
      return null;
    }
    try {
      return MethodHandles.publicLookup()
          .findVirtual(receiver, "getRouteTarget", MethodType.methodType(ROUTE_TARGET_TYPE));
    } catch (NoSuchMethodException | IllegalAccessException | LinkageError ignored) {
      return null;
    }
  }

  @Nullable
  private static MethodHandle findGetMatchedRouteTarget() {
    if (ROUTE_TARGET_TYPE == null) {
      return null;
    }
    try {
      return findGetRouteTarget(
          Class.forName(NAVIGATION_ROUTE_TARGET, false, NavigationState.class.getClassLoader()));
    } catch (ClassNotFoundException | LinkageError ignored) {
      return null;
    }
  }

  @NoMuzzle
  @Nullable
  @SuppressWarnings("unchecked") // RouteTarget is absent from the minimum supported Flow version.
  private static VirtualField<Object, String> findTemplateField() {
    return ROUTE_TARGET_TYPE == null
        ? null
        : (VirtualField<Object, String>) VirtualField.find(ROUTE_TARGET_TYPE, String.class);
  }

  private VaadinRoute() {}
}
