/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v1_11.internal;

import static java.util.logging.Level.FINE;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;
import javax.annotation.Nullable;

final class RequestAccess {
  private static final Logger logger = Logger.getLogger(RequestAccess.class.getName());

  private static final String LAMBDA_REQUEST_CLASS_PREFIX = "com.amazonaws.services.lambda.model.";
  private static final String SECRETS_MANAGER_REQUEST_CLASS_PREFIX =
      "com.amazonaws.services.secretsmanager.model.";
  private static final String STEP_FUNCTIONS_REQUEST_CLASS_PREFIX =
      "com.amazonaws.services.stepfunctions.model.";

  private static final ClassValue<RequestAccess> requestAccessorsCache =
      new ClassValue<RequestAccess>() {
        @Override
        protected RequestAccess computeValue(Class<?> type) {
          return new RequestAccess(type);
        }
      };

  @Nullable
  static String getLambdaArn(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    if (access.getLambdaConfiguration == null) {
      return null;
    }
    Object config = invokeOrNull(access.getLambdaConfiguration, request, Object.class);
    return config != null
        ? invokeOrNull(LambdaFunctionConfigurationAccess.getLambdaArnFromConfiguration, config)
        : null;
  }

  @Nullable
  static String getLambdaName(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getLambdaName, request);
  }

  @Nullable
  static String getLambdaResourceMappingId(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getLambdaResourceMappingId, request);
  }

  @Nullable
  static String getSecretArn(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getSecretArn, request);
  }

  @Nullable
  static String getStepFunctionsActivityArn(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getStepFunctionsActivityArn, request);
  }

  @Nullable
  static String getStateMachineArn(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getStateMachineArn, request);
  }

  @Nullable
  static String getBucketName(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getBucketName, request);
  }

  @Nullable
  static String getQueueUrl(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getQueueUrl, request);
  }

  @Nullable
  static String getQueueName(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getQueueName, request);
  }

  @Nullable
  static String getStreamName(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getStreamName, request);
  }

  @Nullable
  static String getTableName(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getTableName, request);
  }

  @Nullable
  static Map<?, ?> getRequestItems(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getRequestItems, request, Map.class);
  }

  @Nullable
  static String getDynamoDbBatchErrorType(Object response) {
    Class<?> type = response.getClass();
    if (!type.getName()
        .equals(DynamoDbBatchResponseAccess.MODEL_PREFIX + "BatchExecuteStatementResult")) {
      return null;
    }
    DynamoDbBatchResponseAccess access = DynamoDbBatchResponseAccess.CACHE.get(type);
    if (access == null) {
      return null;
    }
    List<?> statements = invokeOrNull(access.responses, response, List.class);
    if (statements != null) {
      for (Object statement : statements) {
        Object error = invokeOrNull(access.error, statement, Object.class);
        if (error != null) {
          String code = invokeOrNull(access.code, error);
          return access.knownCodes.contains(code) ? code : "_OTHER";
        }
      }
    }
    return null;
  }

  /**
   * Returns true if the given WriteRequest contains a PutRequest, false otherwise. Uses reflection
   * to call getPutRequest() on the WriteRequest object.
   */
  static boolean hasPutRequest(Object writeRequest) {
    WriteRequestAccess access = WriteRequestAccess.accessorsCache.get(writeRequest.getClass());
    return access.invokeGetPutRequest(writeRequest) != null;
  }

  /**
   * Returns true if the given WriteRequest contains a DeleteRequest, false otherwise. Uses
   * reflection to call getDeleteRequest() on the WriteRequest object.
   */
  static boolean hasDeleteRequest(Object writeRequest) {
    WriteRequestAccess access = WriteRequestAccess.accessorsCache.get(writeRequest.getClass());
    return access.invokeGetDeleteRequest(writeRequest) != null;
  }

  @Nullable
  static String getSnsTopicArn(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getTopicArn, request);
  }

  @Nullable
  static String getTargetArn(Object request) {
    RequestAccess access = requestAccessorsCache.get(request.getClass());
    return invokeOrNull(access.getTargetArn, request);
  }

  @Nullable
  private static String invokeOrNull(@Nullable MethodHandle method, Object obj) {
    return invokeOrNull(method, obj, String.class);
  }

  @Nullable
  private static <T> T invokeOrNull(
      @Nullable MethodHandle method, Object obj, Class<T> returnType) {
    if (method == null) {
      return null;
    }
    try {
      return returnType.cast(method.invoke(obj));
    } catch (Throwable t) {
      logger.log(FINE, "Failed to invoke AWS SDK request accessor", t);
      return null;
    }
  }

  @Nullable private final MethodHandle getBucketName;
  @Nullable private final MethodHandle getLambdaConfiguration;
  @Nullable private final MethodHandle getLambdaName;
  @Nullable private final MethodHandle getLambdaResourceMappingId;
  @Nullable private final MethodHandle getQueueUrl;
  @Nullable private final MethodHandle getQueueName;
  @Nullable private final MethodHandle getRequestItems;
  @Nullable private final MethodHandle getSecretArn;
  @Nullable private final MethodHandle getStreamName;
  @Nullable private final MethodHandle getTableName;
  @Nullable private final MethodHandle getTopicArn;
  @Nullable private final MethodHandle getTargetArn;
  @Nullable private final MethodHandle getStateMachineArn;
  @Nullable private final MethodHandle getStepFunctionsActivityArn;

  private RequestAccess(Class<?> clz) {
    getBucketName = findAccessorOrNull(clz, "getBucketName");
    getQueueUrl = findAccessorOrNull(clz, "getQueueUrl");
    getQueueName = findAccessorOrNull(clz, "getQueueName");
    getStreamName = findAccessorOrNull(clz, "getStreamName");
    getTableName = findAccessorOrNull(clz, "getTableName");
    getRequestItems = findAccessorOrNull(clz, "getRequestItems", Map.class);
    getTopicArn = findAccessorOrNull(clz, "getTopicArn");
    getTargetArn = findAccessorOrNull(clz, "getTargetArn");

    boolean isLambda = clz.getName().startsWith(LAMBDA_REQUEST_CLASS_PREFIX);
    getLambdaConfiguration = isLambda ? findLambdaGetConfigurationMethod(clz) : null;
    getLambdaName = isLambda ? findAccessorOrNull(clz, "getFunctionName") : null;
    getLambdaResourceMappingId = isLambda ? findAccessorOrNull(clz, "getUUID") : null;
    boolean isSecretsManager = clz.getName().startsWith(SECRETS_MANAGER_REQUEST_CLASS_PREFIX);
    getSecretArn = isSecretsManager ? findAccessorOrNull(clz, "getARN") : null;
    boolean isStepFunction = clz.getName().startsWith(STEP_FUNCTIONS_REQUEST_CLASS_PREFIX);
    getStateMachineArn = isStepFunction ? findAccessorOrNull(clz, "getStateMachineArn") : null;
    getStepFunctionsActivityArn = isStepFunction ? findAccessorOrNull(clz, "getActivityArn") : null;
  }

  @Nullable
  private static MethodHandle findAccessorOrNull(Class<?> clz, String methodName) {
    return findAccessorOrNull(clz, methodName, String.class);
  }

  @Nullable
  private static MethodHandle findAccessorOrNull(
      Class<?> clz, String methodName, Class<?> returnType) {
    try {
      return MethodHandles.publicLookup()
          .findVirtual(clz, methodName, MethodType.methodType(returnType));
    } catch (Throwable ignored) {
      return null;
    }
  }

  @Nullable
  private static MethodHandle findLambdaGetConfigurationMethod(Class<?> clz) {
    try {
      Class<?> returnType =
          Class.forName(
              "com.amazonaws.services.lambda.model.FunctionConfiguration",
              false,
              clz.getClassLoader());
      return findAccessorOrNull(clz, "getConfiguration", returnType);
    } catch (Throwable ignored) {
      return null;
    }
  }

  private static class LambdaFunctionConfigurationAccess {
    private static final MethodHandle getLambdaArnFromConfiguration = findGetLambdaArnMethod();

    @Nullable
    private static MethodHandle findGetLambdaArnMethod() {
      try {
        Class<?> lambdaConfigurationClass =
            Class.forName("com.amazonaws.services.lambda.model.FunctionConfiguration");
        return findAccessorOrNull(lambdaConfigurationClass, "getFunctionArn");
      } catch (Throwable ignored) {
        return null;
      }
    }
  }

  private static final class DynamoDbBatchResponseAccess {
    private static final String MODEL_PREFIX = "com.amazonaws.services.dynamodbv2.model.";
    private static final ClassValue<DynamoDbBatchResponseAccess> CACHE =
        new ClassValue<DynamoDbBatchResponseAccess>() {
          @Override
          @Nullable
          protected DynamoDbBatchResponseAccess computeValue(Class<?> type) {
            try {
              return new DynamoDbBatchResponseAccess(type);
            } catch (ClassNotFoundException ignored) {
              return null;
            }
          }
        };

    @Nullable private final MethodHandle responses;
    @Nullable private final MethodHandle error;
    @Nullable private final MethodHandle code;
    private final Set<String> knownCodes = new HashSet<>();

    DynamoDbBatchResponseAccess(Class<?> type) throws ClassNotFoundException {
      ClassLoader loader = type.getClassLoader();
      Class<?> statementType =
          Class.forName(MODEL_PREFIX + "BatchStatementResponse", false, loader);
      Class<?> errorType = Class.forName(MODEL_PREFIX + "BatchStatementError", false, loader);
      Class<?> codeType =
          Class.forName(MODEL_PREFIX + "BatchStatementErrorCodeEnum", false, loader);
      responses = findAccessorOrNull(type, "getResponses", List.class);
      error = findAccessorOrNull(statementType, "getError", errorType);
      code = findAccessorOrNull(errorType, "getCode");
      for (Object knownCode : codeType.getEnumConstants()) {
        knownCodes.add(knownCode.toString());
      }
    }
  }

  private static class WriteRequestAccess {
    private static final ClassValue<WriteRequestAccess> accessorsCache =
        new ClassValue<WriteRequestAccess>() {
          @Override
          protected WriteRequestAccess computeValue(Class<?> type) {
            return new WriteRequestAccess(type);
          }
        };

    @Nullable private final Method getPutRequest;
    @Nullable private final Method getDeleteRequest;

    private WriteRequestAccess(Class<?> clz) {
      getPutRequest = findMethodOrNull(clz, "getPutRequest");
      getDeleteRequest = findMethodOrNull(clz, "getDeleteRequest");
    }

    @Nullable
    Object invokeGetPutRequest(Object obj) {
      return invokeMethod(getPutRequest, obj);
    }

    @Nullable
    Object invokeGetDeleteRequest(Object obj) {
      return invokeMethod(getDeleteRequest, obj);
    }

    @Nullable
    private static Object invokeMethod(@Nullable Method method, Object obj) {
      if (method == null) {
        return null;
      }
      try {
        return method.invoke(obj);
      } catch (Throwable t) {
        logger.log(FINE, "Failed to invoke AWS SDK write request accessor", t);
        return null;
      }
    }

    @Nullable
    private static Method findMethodOrNull(Class<?> clz, String methodName) {
      try {
        return clz.getMethod(methodName);
      } catch (Throwable ignored) {
        return null;
      }
    }
  }
}
