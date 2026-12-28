/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v1_11.internal;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.semconv.HttpAttributes.HTTP_RESPONSE_STATUS_CODE;
import static io.opentelemetry.semconv.RpcAttributes.RPC_METHOD;

import com.amazonaws.AmazonServiceException;
import com.amazonaws.AmazonWebServiceResult;
import com.amazonaws.Request;
import com.amazonaws.Response;
import com.amazonaws.ResponseMetadata;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.javaagent.tooling.muzzle.NoMuzzle;
import java.util.function.Function;
import javax.annotation.Nullable;

class AwsSdkAttributesExtractor implements AttributesExtractor<Request<?>, Response<?>> {
  private static final boolean CAN_GET_RESPONSE_METADATA = canGetResponseMetadata();
  // copied from RpcIncubatingAttributes
  private static final AttributeKey<String> RPC_SYSTEM = stringKey("rpc.system");
  private static final AttributeKey<String> RPC_SERVICE = stringKey("rpc.service");
  // copied from AwsIncubatingAttributes
  private static final AttributeKey<String> AWS_REQUEST_ID = stringKey("aws.request_id");
  private static final AttributeKey<String> AWS_SECRETSMANAGER_SECRET_ARN =
      stringKey("aws.secretsmanager.secret.arn");
  private static final AttributeKey<String> AWS_LAMBDA_RESOURCE_MAPPING_ID =
      stringKey("aws.lambda.resource_mapping.id");
  private static final AttributeKey<String> AWS_SNS_TOPIC_ARN = stringKey("aws.sns.topic.arn");
  private static final AttributeKey<String> AWS_STEP_FUNCTIONS_ACTIVITY_ARN =
      stringKey("aws.step_functions.activity.arn");
  private static final AttributeKey<String> AWS_STEP_FUNCTIONS_STATE_MACHINE_ARN =
      stringKey("aws.step_functions.state_machine.arn");
  private static final AttributeKey<String> AWS_S3_BUCKET = stringKey("aws.s3.bucket");
  private static final AttributeKey<String> AWS_SQS_QUEUE_URL = stringKey("aws.sqs.queue.url");
  private static final AttributeKey<String> AWS_KINESIS_STREAM_NAME =
      stringKey("aws.kinesis.stream_name");

  // AmazonWebServiceResult is only available in v1.11.33 and later
  private static boolean canGetResponseMetadata() {
    try {
      Class<?> clazz = Class.forName("com.amazonaws.AmazonWebServiceResult");
      clazz.getMethod("getSdkResponseMetadata");
      return true;
    } catch (ClassNotFoundException | NoSuchMethodException ignored) {
      return false;
    }
  }

  @Override
  public void onStart(AttributesBuilder attributes, Context parentContext, Request<?> request) {
    Object originalRequest = request.getOriginalRequest();
    attributes.put(RPC_SYSTEM, "aws-api");
    attributes.put(RPC_SERVICE, request.getServiceName());
    attributes.put(RPC_METHOD, AwsSdkSpanNameExtractor.operationName(request));
    setAttribute(
        attributes,
        AWS_LAMBDA_RESOURCE_MAPPING_ID,
        originalRequest,
        RequestAccess::getLambdaResourceMappingId);
    setAttribute(attributes, AWS_SNS_TOPIC_ARN, originalRequest, RequestAccess::getSnsTopicArn);
    setAttribute(
        attributes,
        AWS_STEP_FUNCTIONS_STATE_MACHINE_ARN,
        originalRequest,
        RequestAccess::getStateMachineArn);
    setAttribute(
        attributes,
        AWS_STEP_FUNCTIONS_ACTIVITY_ARN,
        originalRequest,
        RequestAccess::getStepFunctionsActivityArn);
    setAttribute(attributes, AWS_S3_BUCKET, originalRequest, RequestAccess::getBucketName);
    setAttribute(attributes, AWS_SQS_QUEUE_URL, originalRequest, RequestAccess::getQueueUrl);
    setAttribute(
        attributes, AWS_KINESIS_STREAM_NAME, originalRequest, RequestAccess::getStreamName);
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      Context context,
      Request<?> request,
      @Nullable Response<?> response,
      @Nullable Throwable error) {
    Object awsResp = getAwsResponse(response);
    if (awsResp != null) {
      setAttribute(attributes, AWS_SECRETSMANAGER_SECRET_ARN, awsResp, RequestAccess::getSecretArn);
      setAttribute(
          attributes,
          AWS_LAMBDA_RESOURCE_MAPPING_ID,
          awsResp,
          RequestAccess::getLambdaResourceMappingId);
      setAttribute(attributes, AWS_SNS_TOPIC_ARN, awsResp, RequestAccess::getSnsTopicArn);
      setAttribute(
          attributes,
          AWS_STEP_FUNCTIONS_STATE_MACHINE_ARN,
          awsResp,
          RequestAccess::getStateMachineArn);
      setAttribute(
          attributes,
          AWS_STEP_FUNCTIONS_ACTIVITY_ARN,
          awsResp,
          RequestAccess::getStepFunctionsActivityArn);
    }

    ResponseMetadata responseMetadata = getResponseMetadata(response);
    if (responseMetadata != null) {
      attributes.put(AWS_REQUEST_ID, responseMetadata.getRequestId());
    }
    // a failed call has no Response, but the service exception carries the received values
    if (response == null && error instanceof AmazonServiceException) {
      AmazonServiceException serviceException = (AmazonServiceException) error;
      if (serviceException.getStatusCode() > 0) {
        attributes.put(HTTP_RESPONSE_STATUS_CODE, serviceException.getStatusCode());
      }
      attributes.put(AWS_REQUEST_ID, serviceException.getRequestId());
    }
  }

  @NoMuzzle
  private static ResponseMetadata getResponseMetadata(@Nullable Response<?> response) {
    if (CAN_GET_RESPONSE_METADATA
        && response != null
        && response.getAwsResponse() instanceof AmazonWebServiceResult) {
      AmazonWebServiceResult<?> awsResp = (AmazonWebServiceResult<?>) response.getAwsResponse();
      return awsResp.getSdkResponseMetadata();
    }
    return null;
  }

  private static void setAttribute(
      AttributesBuilder attributes,
      AttributeKey<String> key,
      Object carrier,
      Function<Object, String> getter) {
    attributes.put(key, getter.apply(carrier));
  }

  @Nullable
  private static Object getAwsResponse(@Nullable Response<?> response) {
    if (response == null) {
      return null;
    }
    return response.getAwsResponse();
  }
}
