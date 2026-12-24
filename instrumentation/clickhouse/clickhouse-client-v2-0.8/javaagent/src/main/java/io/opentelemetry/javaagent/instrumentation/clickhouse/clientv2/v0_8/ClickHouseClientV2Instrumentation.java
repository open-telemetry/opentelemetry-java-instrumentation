/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.clickhouse.clientv2.v0_8;

import static io.opentelemetry.javaagent.instrumentation.clickhouse.clientv2.v0_8.ClickHouseClientV2Singletons.instrumenter;
import static net.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.isSubTypeOf;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.returns;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import com.clickhouse.client.api.Client;
import com.clickhouse.client.api.ClientException;
import com.clickhouse.client.api.ServerException;
import io.opentelemetry.context.Context;
import io.opentelemetry.instrumentation.api.incubator.semconv.net.internal.ServerTarget;
import io.opentelemetry.instrumentation.api.instrumenter.ErrorCauseExtractor;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.javaagent.bootstrap.CallDepth;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.clickhouse.client.common.v0_5.ClickHouseDbRequest;
import io.opentelemetry.javaagent.instrumentation.clickhouse.client.common.v0_5.ClickHouseScope;
import io.opentelemetry.javaagent.instrumentation.clickhouse.clientv2.v0_8.ClickHouseClientV2Singletons.CurrentServerInfo;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;

class ClickHouseClientV2Instrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("com.clickhouse.client.api.Client");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(isConstructor(), getClass().getName() + "$ConstructAdvice");
    transformer.applyAdviceToMethod(
        isPublic()
            .and(named("query"))
            .and(takesArgument(0, String.class))
            .and(takesArgument(1, Map.class))
            .and(takesArgument(2, named("com.clickhouse.client.api.query.QuerySettings")))
            .and(returns(isSubTypeOf(CompletableFuture.class))),
        getClass().getName() + "$QueryAdvice");
    transformer.applyAdviceToMethod(
        isPublic()
            .and(named("queryAll"))
            .and(takesArgument(0, String.class))
            .and(returns(List.class)),
        getClass().getName() + "$QueryAllAdvice");
  }

  @SuppressWarnings("unused")
  public static class ConstructAdvice {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.This Client client) {
      ClickHouseClientV2Singletons.captureConfiguredServerTarget(client);
    }
  }

  @SuppressWarnings("unused")
  public static class QueryAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    @Nullable
    public static ClickHouseScope onEnter(
        @Advice.This Client client, @Advice.Argument(0) @Nullable String sqlQuery) {
      CallDepth callDepth = CallDepth.forClass(Client.class);
      if (callDepth.getAndIncrement() > 0 || sqlQuery == null) {
        return null;
      }

      ServerTarget serverTarget = ClickHouseClientV2Singletons.configuredServerTarget(client);
      CurrentServerInfo currentServerInfo = ClickHouseClientV2Singletons.currentServerInfo(client);

      String database = client.getConfiguration().get("database");
      Context parentContext = Context.current();
      ClickHouseDbRequest request =
          ClickHouseDbRequest.create(currentServerInfo.getPeer(), serverTarget, database, sqlQuery);

      return ClickHouseScope.start(instrumenter(), parentContext, request);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This Client client,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Return @Nullable CompletableFuture<?> future,
        @Advice.Enter @Nullable ClickHouseScope scope) {
      CallDepth callDepth = CallDepth.forClass(Client.class);
      if (callDepth.decrementAndGet() > 0
          || QueryAllAdvice.tryDeferCompletion(client, scope, future)
          || scope == null) {
        return;
      }

      if (throwable != null || future == null) {
        scope.end(throwable);
      } else {
        scope.endOnCompletion(future);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class QueryAllAdvice {
    private static final ScopedThreadValue<QueryAllOperation> currentOperation =
        new ScopedThreadValue<>();

    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static QueryAllOperation onEnter(@Advice.This Client client) {
      QueryAllOperation operation = new QueryAllOperation(client);
      operation.previous = currentOperation.set(operation);
      return operation;
    }

    static boolean tryDeferCompletion(
        Client client, @Nullable ClickHouseScope scope, @Nullable CompletableFuture<?> future) {
      QueryAllOperation operation = currentOperation.get();
      if (operation == null || operation.client != client || operation.claimed) {
        return false;
      }

      // Only the query that supplies the response belongs to queryAll, not queries made by a
      // caller-supplied record allocator while reading that response.
      operation.claimed = true;
      if (scope != null) {
        operation.future = future;
        operation.completion = scope.deferEnd();
      }
      return true;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable QueryAllOperation operation,
        @Advice.Thrown @Nullable Throwable throwable) {
      if (operation == null) {
        return;
      }
      currentOperation.restore(operation.previous);
      Consumer<Throwable> completion = operation.completion;
      if (completion != null) {
        // queryAll wraps both failed futures and response read failures in ClientException.
        Throwable cause = throwable instanceof ClientException ? throwable.getCause() : null;
        if (cause != null) {
          cause = ErrorCauseExtractor.getDefault().extract(cause);
        }
        // A server error from response processing is not a status of the underlying query.
        if (cause instanceof ServerException
            && operation.future != null
            && !operation.future.isCompletedExceptionally()) {
          cause = null;
        }
        completion.accept(cause == null ? throwable : cause);
      }
    }
  }

  public static class QueryAllOperation {
    private final Client client;
    @Nullable private QueryAllOperation previous;
    @Nullable private CompletableFuture<?> future;
    @Nullable private Consumer<Throwable> completion;
    private boolean claimed;

    private QueryAllOperation(Client client) {
      this.client = client;
    }
  }
}
