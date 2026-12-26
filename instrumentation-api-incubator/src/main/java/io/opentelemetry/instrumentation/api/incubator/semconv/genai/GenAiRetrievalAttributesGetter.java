/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.api.incubator.semconv.genai;

import io.opentelemetry.api.common.Value;
import javax.annotation.Nullable;

/**
 * An interface for getting GenAI retrieval attributes (used by {@code retrieval} operations).
 *
 * <p>Retrieval operations are executions of a GenAI framework's retrieval pipeline, such as a
 * document retriever. Calls to databases and search services should follow the database semantic
 * conventions instead.
 *
 * <p>Instrumentation authors will create implementations of this interface for their specific
 * library/framework. It will be used by {@link GenAiRetrievalAttributesExtractor} to obtain the
 * various GenAI retrieval attributes in a type-generic way.
 */
public interface GenAiRetrievalAttributesGetter<REQUEST, RESPONSE> {

  /** Returns the value of {@code gen_ai.operation.name}. Defaults to {@code "retrieval"}. */
  default String getOperationName(REQUEST request) {
    return "retrieval";
  }

  /**
   * Returns the value of {@code gen_ai.retrieval.top_k}, the maximum number of documents the
   * retriever was asked to return.
   */
  @Nullable
  default Long getRetrievalTopK(REQUEST request) {
    return null;
  }

  /**
   * Returns the opt-in value of {@code gen_ai.retrieval.query.text}. Only called when message
   * content capture is enabled.
   */
  @Nullable
  default String getRetrievalQueryText(REQUEST request) {
    return null;
  }

  /**
   * Returns the opt-in structured value of {@code gen_ai.retrieval.documents}, an array of objects
   * that contain the {@code id} and {@code score} of each document when available. Only called when
   * message content capture is enabled.
   */
  @Nullable
  default Value<?> getRetrievalDocuments(REQUEST request, @Nullable RESPONSE response) {
    return null;
  }

  /**
   * Returns the value of {@code error.type} when the retrieval ended in an error. Defaults to the
   * exception class name when {@code error} is non-null.
   */
  @Nullable
  default String getErrorType(
      REQUEST request, @Nullable RESPONSE response, @Nullable Throwable error) {
    return error != null ? error.getClass().getName() : null;
  }
}
