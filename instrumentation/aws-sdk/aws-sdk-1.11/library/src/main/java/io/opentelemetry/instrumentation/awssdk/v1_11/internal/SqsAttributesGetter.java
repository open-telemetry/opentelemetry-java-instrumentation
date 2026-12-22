/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v1_11.internal;

import static java.util.Collections.emptyList;
import static java.util.Collections.singletonList;

import com.amazonaws.Request;
import com.amazonaws.Response;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingAttributesGetter;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusBuilder;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nullable;

class SqsAttributesGetter implements MessagingAttributesGetter<Request<?>, Response<?>> {

  // copied from MessagingIncubatingAttributes.MessagingSystemIncubatingValues
  private static final String AWS_SQS = "aws.sqs";

  @Override
  public String getSystem(Request<?> request) {
    return AWS_SQS;
  }

  @Override
  public String getDestination(Request<?> request) {
    Object originalRequest = request.getOriginalRequest();
    String queueUrl = RequestAccess.getQueueUrl(originalRequest);
    if (queueUrl == null) {
      return null;
    }
    int i = queueUrl.lastIndexOf('/');
    return i > 0 ? queueUrl.substring(i + 1) : null;
  }

  @Nullable
  @Override
  public String getDestinationTemplate(Request<?> request) {
    return null;
  }

  @Override
  public boolean isTemporaryDestination(Request<?> request) {
    return false;
  }

  @Override
  public boolean isAnonymousDestination(Request<?> request) {
    return false;
  }

  @Override
  @Nullable
  public String getConversationId(Request<?> request) {
    return null;
  }

  @Override
  @Nullable
  public String getMessageId(Request<?> request, @Nullable Response<?> response) {
    return SqsAccess.getMessageId(response);
  }

  @Nullable
  @Override
  public String getClientId(Request<?> request) {
    return null;
  }

  @Nullable
  @Override
  public Long getBatchMessageCount(Request<?> request, @Nullable Response<?> response) {
    return SqsAccess.getBatchMessageCount(request);
  }

  @Override
  @Nullable
  public String getErrorType(
      Request<?> request, @Nullable Response<?> response, @Nullable Throwable error) {
    return error != null
        ? MessagingAttributesGetter.super.getErrorType(request, response, error)
        : SqsAccess.getBatchErrorType(response);
  }

  void extractSpanStatus(
      SpanStatusBuilder status,
      Request<?> request,
      @Nullable Response<?> response,
      @Nullable Throwable error) {
    if (getErrorType(request, response, error) != null) {
      status.setStatus(StatusCode.ERROR);
    }
  }

  @Override
  public List<String> getMessageHeader(Request<?> request, String name) {
    String value = SqsAccess.getMessageAttribute(request, name);
    return value != null ? singletonList(value) : emptyList();
  }

  @Override
  public Collection<String> getMessageHeaderNames(Request<?> request) {
    return SqsAccess.getMessageAttributeNames(request);
  }
}
