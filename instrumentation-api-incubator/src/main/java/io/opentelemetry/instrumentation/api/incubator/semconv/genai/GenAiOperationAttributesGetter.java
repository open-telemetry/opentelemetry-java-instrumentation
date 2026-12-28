/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import javax.annotation.Nullable;

/**
 * An interface for getting GenAI operation attributes common to all GenAI span types.
 *
 * <p>Instrumentation authors will create implementations of this interface (or its sub-interfaces)
 * for their specific library/framework. It will be used by {@link GenAiSpanNameExtractor} and the
 * various GenAI attributes extractors to obtain attributes in a type-generic way.
 */
public interface GenAiOperationAttributesGetter<REQUEST, RESPONSE> {

  /**
   * Returns the value of {@code gen_ai.operation.name} (e.g. {@code chat}, {@code execute_tool}).
   */
  String getOperationName(REQUEST request);

  /**
   * Returns the target of the operation used to construct the span name (after the operation name).
   *
   * <p>For inference operations this is the request model. For {@code execute_tool} it is the tool
   * name. Returning {@code null} or an empty string causes the span name to fall back to {@code
   * gen_ai.operation.name}.
   */
  @Nullable
  String getOperationTarget(REQUEST request);

  /**
   * Returns the {@code error.type} value for the operation.
   *
   * <p>The default implementation returns the exception class name, or {@code null} if there is no
   * exception.
   *
   * <p>The cardinality of the error type should be low. Implementations are recommended to document
   * the custom values they support.
   */
  @Nullable
  default String getErrorType(
      REQUEST request, @Nullable RESPONSE response, @Nullable Throwable error) {
    return error == null ? null : error.getClass().getName();
  }
}
