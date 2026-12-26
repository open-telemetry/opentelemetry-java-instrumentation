/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.spring.ai.v1_0;

import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.List;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.Query;

class VectorStoreDocumentRetrieverInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("retrieve")
            .and(takesArguments(1))
            .and(takesArgument(0, named("org.springframework.ai.rag.Query"))),
        getClass().getName() + "$RetrieveAdvice");
  }

  @SuppressWarnings("unused")
  public static class RetrieveAdvice {

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static RetrievalAdviceScope onEnter(
        @Advice.Argument(0) @Nullable Query query,
        @Advice.FieldValue("topK") @Nullable Integer topK) {
      return RetrievalAdviceScope.start(query, topK);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Return @Nullable List<Document> documents,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable RetrievalAdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(documents, throwable);
      }
    }
  }
}
