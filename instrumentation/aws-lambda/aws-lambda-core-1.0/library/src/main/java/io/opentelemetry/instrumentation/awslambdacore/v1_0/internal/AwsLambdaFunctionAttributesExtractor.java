/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awslambdacore.v1_0.internal;

import com.amazonaws.services.lambda.runtime.Context;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.awslambdacore.v1_0.AwsLambdaRequest;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import javax.annotation.Nullable;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class AwsLambdaFunctionAttributesExtractor
    implements AttributesExtractor<AwsLambdaRequest, Object> {

  // copied from FaasIncubatingAttributes
  private static final AttributeKey<String> FAAS_INVOCATION_ID =
      AttributeKey.stringKey("faas.invocation.id");
  // copied from CloudIncubatingAttributes
  private static final AttributeKey<String> CLOUD_ACCOUNT_ID =
      AttributeKey.stringKey("cloud.account.id");
  // copied from CloudIncubatingAttributes
  private static final AttributeKey<String> CLOUD_RESOURCE_ID =
      AttributeKey.stringKey("cloud.resource_id");

  @Nullable private static final MethodHandle GET_FUNCTION_ARN;
  @Nullable private static final MethodHandle GET_FUNCTION_VERSION;

  static {
    MethodHandles.Lookup lookup = MethodHandles.publicLookup();
    MethodHandle getFunctionArn;
    try {
      getFunctionArn =
          lookup.findVirtual(
              Context.class, "getInvokedFunctionArn", MethodType.methodType(String.class));
    } catch (NoSuchMethodException | IllegalAccessException ignored) {
      getFunctionArn = null;
    }
    GET_FUNCTION_ARN = getFunctionArn;

    MethodHandle getFunctionVersion;
    try {
      getFunctionVersion =
          lookup.findVirtual(
              Context.class, "getFunctionVersion", MethodType.methodType(String.class));
    } catch (NoSuchMethodException | IllegalAccessException ignored) {
      getFunctionVersion = null;
    }
    GET_FUNCTION_VERSION = getFunctionVersion;
  }

  // cached accountId value
  @Nullable private volatile String accountId;

  @Override
  public void onStart(
      AttributesBuilder attributes,
      io.opentelemetry.context.Context parentContext,
      AwsLambdaRequest request) {
    Context awsContext = request.getAwsContext();
    attributes.put(FAAS_INVOCATION_ID, awsContext.getAwsRequestId());
    String arn = getFunctionArn(awsContext);
    attributes.put(CLOUD_RESOURCE_ID, resolveFunctionArn(arn, getFunctionVersion(awsContext)));
    attributes.put(CLOUD_ACCOUNT_ID, getAccountId(arn));
  }

  @Override
  public void onEnd(
      AttributesBuilder attributes,
      io.opentelemetry.context.Context context,
      AwsLambdaRequest request,
      @Nullable Object response,
      @Nullable Throwable error) {}

  @Nullable
  private static String getFunctionArn(Context awsContext) {
    if (GET_FUNCTION_ARN == null) {
      return null;
    }
    try {
      return (String) GET_FUNCTION_ARN.invoke(awsContext);
    } catch (Throwable ignored) {
      return null;
    }
  }

  @Nullable
  private static String getFunctionVersion(Context awsContext) {
    if (GET_FUNCTION_VERSION == null) {
      return null;
    }
    try {
      return (String) GET_FUNCTION_VERSION.invoke(awsContext);
    } catch (Throwable ignored) {
      return null;
    }
  }

  @Nullable
  private static String resolveFunctionArn(@Nullable String arn, @Nullable String functionVersion) {
    if (arn == null || functionVersion == null || functionVersion.isEmpty()) {
      return arn;
    }
    String functionArnPrefix = ":function:";
    int functionNameStart = arn.indexOf(functionArnPrefix);
    int qualifierStart = arn.lastIndexOf(':');
    if (functionNameStart < 0 || qualifierStart <= functionNameStart + functionArnPrefix.length()) {
      return arn;
    }
    String qualifier = arn.substring(qualifierStart + 1);
    if (isNumeric(qualifier)) {
      return arn;
    }
    return arn.substring(0, qualifierStart + 1) + functionVersion;
  }

  private static boolean isNumeric(String value) {
    if (value.isEmpty()) {
      return false;
    }
    for (int i = 0; i < value.length(); i++) {
      if (value.charAt(i) < '0' || value.charAt(i) > '9') {
        return false;
      }
    }
    return true;
  }

  @Nullable
  private String getAccountId(@Nullable String arn) {
    if (arn == null) {
      return null;
    }
    if (accountId == null) {
      String[] arnParts = arn.split(":");
      if (arnParts.length >= 5) {
        accountId = arnParts[4];
      }
    }
    return accountId;
  }
}
