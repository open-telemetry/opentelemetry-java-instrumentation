/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapPropagator;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nullable;
import software.amazon.awssdk.core.SdkRequest;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.MessageAttributeValue;
import software.amazon.awssdk.services.sns.model.PublishRequest;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
// this class is only used from SnsAccess from method with @NoMuzzle annotation
public class SnsImpl {
  static {
    // Force loading of SnsClient; this ensures that an exception is thrown at this point when the
    // SNS library is not present, which will cause SnsAccess to have enabled=false in library mode.
    @SuppressWarnings("unused")
    String ensureLoadedDummy = SnsClient.class.getName();
  }

  private SnsImpl() {}

  static SdkRequest modifyRequest(
      SdkRequest request, Context otelContext, TextMapPropagator messagingPropagator) {
    if (messagingPropagator == null) {
      return null;
    } else if (request instanceof PublishRequest) {
      return injectIntoPublishRequest((PublishRequest) request, otelContext, messagingPropagator);
    } else {
      // NB: We do not support PublishBatchRequest which was only introduced in 2.17.84.
      // To add support, some targeted use of @NoMuzzle + checks that the needed class
      // is available should work. See
      // https://github.com/open-telemetry/opentelemetry-java-instrumentation/pull/8830#discussion_r1247570985
      return null;
    }
  }

  // Adapted from SqsImpl.injectIntoSendMessageRequest to use SNS SDK types.
  private static SdkRequest injectIntoPublishRequest(
      PublishRequest request, Context otelContext, TextMapPropagator messagingPropagator) {
    Map<String, MessageAttributeValue> messageAttributes =
        new HashMap<>(request.messageAttributes());
    if (!injectIntoMessageAttributes(messageAttributes, otelContext, messagingPropagator)) {
      return request;
    }
    return request.toBuilder().messageAttributes(messageAttributes).build();
  }

  // Adapted from SqsImpl.injectIntoMessageAttributes to use the SNS message attribute type.
  private static boolean injectIntoMessageAttributes(
      Map<String, MessageAttributeValue> messageAttributes,
      Context otelContext,
      TextMapPropagator messagingPropagator) {
    messagingPropagator.inject(otelContext, messageAttributes, SnsImpl::setMessageAttribute);

    // Return whether the injection resulted in an attribute count that is still supported.
    // See https://docs.aws.amazon.com/sns/latest/dg/sns-message-attributes.html
    // While non-raw delivery would support an arbitrary number, that is something configured in
    // the subscription, and adding more attributes might result in odd behavior (e.g. we might
    // push out other attributes)
    return messageAttributes.size() <= 10;
  }

  private static void setMessageAttribute(
      @Nullable Map<String, MessageAttributeValue> carrier, String key, String value) {
    if (carrier != null) {
      carrier.put(
          key, MessageAttributeValue.builder().stringValue(value).dataType("String").build());
    }
  }
}
