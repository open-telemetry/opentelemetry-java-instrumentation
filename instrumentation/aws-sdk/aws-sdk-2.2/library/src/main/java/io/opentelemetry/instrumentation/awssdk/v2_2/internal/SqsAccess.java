/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static java.util.Collections.emptyList;

import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.internal.Timer;
import io.opentelemetry.javaagent.tooling.muzzle.NoMuzzle;
import java.util.Collection;
import javax.annotation.Nullable;
import software.amazon.awssdk.core.SdkRequest;
import software.amazon.awssdk.core.SdkResponse;
import software.amazon.awssdk.core.interceptor.Context;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;

// helper class for calling methods that use sqs types in SqsImpl
// if SqsImpl is not present these methods are no op
final class SqsAccess {
  private SqsAccess() {}

  private static final boolean ENABLED = PluginImplUtil.isImplPresent("SqsImpl");

  @NoMuzzle
  static boolean afterReceiveMessageExecution(
      Context.AfterExecution context,
      ExecutionAttributes executionAttributes,
      TracingExecutionInterceptor config,
      Timer timer) {
    return ENABLED
        && SqsImpl.afterReceiveMessageExecution(context, executionAttributes, config, timer);
  }

  /**
   * Returns {@code null} (not the unmodified {@code request}!) if nothing matched, so that other
   * handling can be tried.
   */
  @Nullable
  @NoMuzzle
  static SdkRequest modifyRequest(
      SdkRequest request,
      io.opentelemetry.context.Context otelContext,
      boolean useXrayPropagator,
      TextMapPropagator messagingPropagator) {
    return ENABLED
        ? SqsImpl.modifyRequest(request, otelContext, useXrayPropagator, messagingPropagator)
        : null;
  }

  @Nullable
  @NoMuzzle
  static SdkRequest prepareBatchRequest(
      SdkRequest request,
      ExecutionAttributes executionAttributes,
      io.opentelemetry.context.Context parentContext,
      Instrumenter<SqsCreateRequest, Void> producerCreateInstrumenter,
      boolean useXrayPropagator,
      TextMapPropagator messagingPropagator,
      boolean messageCreateSpansEnabled) {
    return ENABLED
        ? SqsImpl.prepareBatchRequest(
            request,
            executionAttributes,
            parentContext,
            producerCreateInstrumenter,
            useXrayPropagator,
            messagingPropagator,
            messageCreateSpansEnabled)
        : null;
  }

  @NoMuzzle
  static boolean isSqsProducerRequest(SdkRequest request) {
    return ENABLED && SqsImpl.isSqsProducerRequest(request);
  }

  @NoMuzzle
  static boolean isBatchRequest(SdkRequest request) {
    return ENABLED && SqsImpl.isBatchRequest(request);
  }

  @NoMuzzle
  static boolean isSqsDeleteRequest(SdkRequest request) {
    return ENABLED && SqsImpl.isSqsDeleteRequest(request);
  }

  @NoMuzzle
  static String getQueueUrl(SdkRequest request) {
    return ENABLED ? SqsImpl.getQueueUrl(request) : null;
  }

  @NoMuzzle
  @Nullable
  static Long getBatchMessageCount(SdkRequest request) {
    return ENABLED ? SqsImpl.getBatchMessageCount(request) : null;
  }

  @NoMuzzle
  static String getMessageAttribute(SdkRequest request, String name) {
    return ENABLED ? SqsImpl.getMessageAttribute(request, name) : null;
  }

  @NoMuzzle
  static Collection<String> getMessageAttributeNames(SdkRequest request) {
    return ENABLED ? SqsImpl.getMessageAttributeNames(request) : emptyList();
  }

  @NoMuzzle
  static String getMessageId(SdkResponse response) {
    return ENABLED ? SqsImpl.getMessageId(response) : null;
  }

  @NoMuzzle
  @Nullable
  static String getBatchErrorType(@Nullable Response response) {
    return ENABLED && response != null
        ? SqsImpl.getBatchErrorType(response.getSdkResponse())
        : null;
  }
}
