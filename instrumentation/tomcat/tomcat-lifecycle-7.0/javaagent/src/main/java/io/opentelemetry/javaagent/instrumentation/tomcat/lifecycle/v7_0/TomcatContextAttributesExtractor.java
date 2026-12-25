/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.tomcat.lifecycle.v7_0;

import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import javax.annotation.Nullable;

final class TomcatContextAttributesExtractor
    implements AttributesExtractor<org.apache.catalina.Context, Void> {

  private static final AttributeKey<String> TOMCAT_CONTEXT =
      AttributeKey.stringKey("tomcat.context");

  @Override
  public void onStart(
      AttributesBuilder attributes,
      Context parentContext,
      org.apache.catalina.Context tomcatContext) {
    attributes.put(TOMCAT_CONTEXT, contextName(tomcatContext));
  }

  // same value as the "context" key of the Tomcat Manager MBean used by the JMX metrics: the
  // context name with a leading slash. Unlike getPath(), it is "/" for the root application and
  // keeps the version of parallel deployments, for example "/app##v1".
  private static String contextName(org.apache.catalina.Context tomcatContext) {
    String name = tomcatContext.getName();
    if (name == null || name.isEmpty()) {
      return "/";
    }
    return name.startsWith("/") ? name : "/" + name;
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      org.apache.catalina.Context tomcatContext,
      @Nullable Void unused,
      @Nullable Throwable error) {}
}
