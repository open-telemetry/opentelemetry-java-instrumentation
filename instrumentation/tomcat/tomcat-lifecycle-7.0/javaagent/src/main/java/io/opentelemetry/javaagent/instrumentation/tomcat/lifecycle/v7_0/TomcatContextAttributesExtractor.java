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
    attributes.put(TOMCAT_CONTEXT, tomcatContext.getPath());
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      org.apache.catalina.Context tomcatContext,
      @Nullable Void unused,
      @Nullable Throwable error) {}
}
