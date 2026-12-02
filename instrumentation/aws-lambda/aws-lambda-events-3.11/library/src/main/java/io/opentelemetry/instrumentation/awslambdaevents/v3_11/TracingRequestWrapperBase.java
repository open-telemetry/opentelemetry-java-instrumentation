/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awslambdaevents.v3_11;

import static java.util.Collections.emptyMap;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import io.opentelemetry.instrumentation.api.internal.HttpConstants;
import io.opentelemetry.instrumentation.awslambdacore.v1_0.TracingRequestHandler;
import io.opentelemetry.instrumentation.awslambdacore.v1_0.internal.MapUtils;
import io.opentelemetry.instrumentation.awslambdacore.v1_0.internal.WrappedLambda;
import io.opentelemetry.instrumentation.awslambdacore.v1_0.internal.WrapperConfiguration;
import io.opentelemetry.instrumentation.awslambdaevents.common.v2_2.internal.AwsLambdaEventsInstrumenterFactory;
import io.opentelemetry.instrumentation.awslambdaevents.common.v2_2.internal.LambdaParameters;
import io.opentelemetry.sdk.OpenTelemetrySdk;
import io.opentelemetry.sdk.autoconfigure.AutoConfiguredOpenTelemetrySdk;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Map;
import java.util.function.BiFunction;

/**
 * Base abstract wrapper for {@link TracingRequestHandler}. Provides: - delegation to a lambda via
 * env property OTEL_INSTRUMENTATION_AWS_LAMBDA_HANDLER in package.ClassName::methodName format
 */
abstract class TracingRequestWrapperBase<I, O> extends TracingRequestHandler<I, O> {
  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.aws-lambda-events-3.11";

  private final WrappedLambda wrappedLambda;
  private final Method targetMethod;
  private final BiFunction<I, Class<?>, Object> parameterMapper;

  protected TracingRequestWrapperBase(BiFunction<I, Class<?>, Object> parameterMapper) {
    this(
        AutoConfiguredOpenTelemetrySdk.initialize(),
        WrappedLambda.fromConfiguration(),
        parameterMapper);
  }

  private TracingRequestWrapperBase(
      AutoConfiguredOpenTelemetrySdk autoConfiguredSdk,
      WrappedLambda wrappedLambda,
      BiFunction<I, Class<?>, Object> parameterMapper) {
    this(
        autoConfiguredSdk.getOpenTelemetrySdk(),
        wrappedLambda,
        parameterMapper,
        WrapperConfiguration.flushTimeout(autoConfiguredSdk));
  }

  // Visible for testing
  TracingRequestWrapperBase(
      OpenTelemetrySdk openTelemetrySdk,
      WrappedLambda wrappedLambda,
      BiFunction<I, Class<?>, Object> parameterMapper) {
    this(
        openTelemetrySdk,
        wrappedLambda,
        parameterMapper,
        WrapperConfiguration.flushTimeout(openTelemetrySdk));
  }

  private TracingRequestWrapperBase(
      OpenTelemetrySdk openTelemetrySdk,
      WrappedLambda wrappedLambda,
      BiFunction<I, Class<?>, Object> parameterMapper,
      Duration flushTimeout) {
    super(
        openTelemetrySdk,
        flushTimeout,
        AwsLambdaEventsInstrumenterFactory.createInstrumenter(
            openTelemetrySdk,
            INSTRUMENTATION_NAME,
            HttpConstants.KNOWN_METHODS,
            HttpConstants.SENSITIVE_QUERY_PARAMETERS));
    this.wrappedLambda = wrappedLambda;
    this.targetMethod = wrappedLambda.getRequestTargetMethod();
    this.parameterMapper = parameterMapper;
  }

  @Override
  @SuppressWarnings("unchecked") // casting reflection result
  protected O doHandleRequest(I input, Context context) {
    Object[] parameters = LambdaParameters.toArray(targetMethod, input, context, parameterMapper);
    O result;
    try {
      result = (O) targetMethod.invoke(wrappedLambda.getTargetObject(), parameters);
    } catch (IllegalAccessException e) {
      throw new IllegalStateException("Method is inaccessible", e);
    } catch (InvocationTargetException e) {
      throw (e.getCause() instanceof RuntimeException
          ? (RuntimeException) e.getCause()
          : new IllegalStateException(e.getTargetException()));
    }
    return result;
  }

  @Override
  protected final Map<String, String> extractHttpHeaders(I input) {
    if (input instanceof APIGatewayProxyRequestEvent) {
      return MapUtils.emptyIfNull(((APIGatewayProxyRequestEvent) input).getHeaders());
    }
    return emptyMap();
  }
}
