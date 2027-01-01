/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0.SpringAiRetrievalSingletons.retrievalInstrumenter;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import java.util.List;
import javax.annotation.Nullable;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;
import org.springframework.ai.rag.retrieval.search.DocumentRetriever;

/**
 * Records a single span for retrievers that delegate to other retrievers, such as caching or
 * composite retrievers.
 */
public class RetrievalAdviceScope {
  private final CallDepth callDepth;
  @Nullable private final SpringAiRetrievalRequest request;
  @Nullable private final Context context;
  @Nullable private final Scope scope;

  private RetrievalAdviceScope(
      CallDepth callDepth,
      @Nullable SpringAiRetrievalRequest request,
      @Nullable Context context,
      @Nullable Scope scope) {
    this.callDepth = callDepth;
    this.request = request;
    this.context = context;
    this.scope = scope;
  }

  public static RetrievalAdviceScope start(@Nullable Query query, @Nullable Integer topK) {
    CallDepth callDepth = CallDepth.forClass(DocumentRetriever.class);
    if (callDepth.getAndIncrement() > 0) {
      return new RetrievalAdviceScope(callDepth, null, null, null);
    }
    SpringAiRetrievalRequest request = SpringAiRetrievalRequest.create(query, topK);
    Context parentContext = Context.current();
    if (!retrievalInstrumenter().shouldStart(parentContext, request)) {
      return new RetrievalAdviceScope(callDepth, null, null, null);
    }
    Context context = retrievalInstrumenter().start(parentContext, request);
    return new RetrievalAdviceScope(callDepth, request, context, context.makeCurrent());
  }

  public void end(@Nullable List<Document> documents, @Nullable Throwable throwable) {
    if (scope != null) {
      scope.close();
    }
    if (callDepth.decrementAndGet() > 0) {
      return;
    }
    if (context != null && request != null) {
      retrievalInstrumenter().end(context, request, documents, throwable);
    }
  }
}
