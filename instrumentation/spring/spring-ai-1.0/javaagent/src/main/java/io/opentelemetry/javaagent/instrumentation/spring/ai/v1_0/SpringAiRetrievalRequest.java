/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import com.google.auto.value.AutoValue;
import javax.annotation.Nullable;
import org.springframework.ai.rag.Query;

@AutoValue
abstract class SpringAiRetrievalRequest {

  static SpringAiRetrievalRequest create(@Nullable Query query, @Nullable Integer topK) {
    return new AutoValue_SpringAiRetrievalRequest(
        query == null ? null : query.text(), topK == null ? null : topK.longValue());
  }

  @Nullable
  abstract String queryText();

  @Nullable
  abstract Long topK();
}
