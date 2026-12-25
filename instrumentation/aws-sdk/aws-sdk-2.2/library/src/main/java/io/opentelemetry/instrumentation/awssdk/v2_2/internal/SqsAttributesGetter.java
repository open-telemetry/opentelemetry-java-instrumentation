/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingAttributesGetter;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusBuilder;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;
import software.amazon.awssdk.core.SdkRequest;
import software.amazon.awssdk.core.SdkResponse;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class SqsAttributesGetter
    implements MessagingAttributesGetter<ExecutionAttributes, Response> {

  // copied from MessagingIncubatingAttributes.MessagingSystemIncubatingValues
  private static final String AWS_SQS = "aws.sqs";

  @Override
  public String getSystem(ExecutionAttributes request) {
    return AWS_SQS;
  }

  @Override
  public String getDestination(ExecutionAttributes request) {
    SdkRequest sdkRequest = request.getAttribute(TracingExecutionInterceptor.SDK_REQUEST_ATTRIBUTE);
    String queueUrl = SqsAccess.getQueueUrl(sdkRequest);
    if (queueUrl != null) {
      int i = queueUrl.lastIndexOf('/');
      if (i > 0) {
        return queueUrl.substring(i + 1);
      }
    }
    return null;
  }

  @Nullable
  @Override
  public String getDestinationTemplate(ExecutionAttributes request) {
    return null;
  }

  @Override
  public boolean isTemporaryDestination(ExecutionAttributes request) {
    return false;
  }

  @Override
  public boolean isAnonymousDestination(ExecutionAttributes request) {
    return false;
  }

  @Override
  @Nullable
  public String getConversationId(ExecutionAttributes request) {
    return null;
  }

  @Override
  @Nullable
  public String getMessageId(ExecutionAttributes request, @Nullable Response response) {
    if (response != null && response.getSdkResponse() != null) {
      SdkResponse sdkResponse = response.getSdkResponse();
      return SqsAccess.getMessageId(sdkResponse);
    }
    return null;
  }

  @Nullable
  @Override
  public String getClientId(ExecutionAttributes request) {
    return null;
  }

  @Nullable
  @Override
  public Long getBatchMessageCount(ExecutionAttributes request, @Nullable Response response) {
    SdkRequest sdkRequest = request.getAttribute(TracingExecutionInterceptor.SDK_REQUEST_ATTRIBUTE);
    return SqsAccess.getBatchMessageCount(sdkRequest);
  }

  @Override
  @Nullable
  public String getErrorType(
      ExecutionAttributes request, @Nullable Response response, @Nullable Throwable error) {
    return error != null ? error.getClass().getName() : SqsAccess.getBatchErrorType(response);
  }

  void extractSpanStatus(
      SpanStatusBuilder status,
      ExecutionAttributes request,
      @Nullable Response response,
      @Nullable Throwable error) {
    if (getErrorType(request, response, error) != null) {
      status.setStatus(StatusCode.ERROR);
    }
  }

  @Override
  public List<String> getMessageHeader(ExecutionAttributes request, String name) {
    SdkRequest sdkRequest = request.getAttribute(TracingExecutionInterceptor.SDK_REQUEST_ATTRIBUTE);
    String value = SqsAccess.getMessageAttribute(sdkRequest, name);
    return value != null ? singletonList(value) : emptyList();
  }

  @Override
  public Collection<String> getMessageHeaderNames(ExecutionAttributes request) {
    SdkRequest sdkRequest = request.getAttribute(TracingExecutionInterceptor.SDK_REQUEST_ATTRIBUTE);
    return SqsAccess.getMessageAttributeNames(sdkRequest);
  }
}
