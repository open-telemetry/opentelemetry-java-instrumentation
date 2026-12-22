/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v4_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static io.opentelemetry.javaagent.instrumentation.jedis.v4_0.JedisSingletons.instrumenter;
import static io.opentelemetry.javaagent.instrumentation.jedis.v4_0.JedisSingletons.setConnectionInfo;
import static net.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.RedisServerTarget;
import io.opentelemetry.instrumentation.api.internal.ScopedThreadValue;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.jedis.common.JedisRequestContext;
import java.net.Socket;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import redis.clients.jedis.CommandArguments;
import redis.clients.jedis.Connection;
import redis.clients.jedis.DefaultJedisSocketFactory;
import redis.clients.jedis.JedisSocketFactory;

class JedisConnectionInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("redis.clients.jedis.Connection");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(isConstructor(), getClass().getName() + "$ConstructorAdvice");

    transformer.applyAdviceToMethod(
        named("connect").and(takesArguments(0)), getClass().getName() + "$ConnectAdvice");

    transformer.applyAdviceToMethod(
        named("sendCommand").and(takesArguments(named("redis.clients.jedis.CommandArguments"))),
        getClass().getName() + "$SendCommandAdvice");

    transformer.applyAdviceToMethod(
        named("executeCommand"), getClass().getName() + "$ExecuteCommandAdvice");

    transformer.applyAdviceToMethod(
        named("initializeFromClientConfig"), getClass().getName() + "$InitializationAdvice");

    transformer.applyAdviceToMethod(
        named("getMany").and(takesArguments(1)), getClass().getName() + "$ManyResponseAdvice");

    transformer.applyAdviceToMethod(
        named("getObjectMultiBulkReply").and(takesArguments(0)),
        getClass().getName() + "$TransactionResponseAdvice");

    transformer.applyAdviceToMethod(
        named("readProtocolWithCheckingBroken").and(takesArguments(0)),
        getClass().getName() + "$ConnectionReplyAdvice");
  }

  static final class PendingSend extends AdviceScope {
    private static final ScopedThreadValue<PendingSend> currentPendingSend =
        new ScopedThreadValue<>();

    private final Connection connection;
    private final JedisRequest request;
    @Nullable private final PendingSend previous;
    @Nullable private AdviceScope started;
    private boolean targetSelected;

    PendingSend(Connection connection, JedisRequest request) {
      super(null, null, request);
      this.connection = connection;
      this.request = request;
      previous = currentPendingSend.set(this);
    }

    static void start(Connection connection, @Nullable RedisServerTarget target) {
      PendingSend pending = currentPendingSend.get();
      if (pending != null && pending.connection == connection) {
        pending.start(target);
      }
    }

    private void start(@Nullable RedisServerTarget target) {
      if (!targetSelected) {
        targetSelected = true;
        started = AdviceScope.start(request.withServerTarget(target));
      }
    }

    @Override
    public void end(@Nullable Socket socket, @Nullable Throwable throwable) {
      currentPendingSend.restore(previous);
      if (!targetSelected) {
        started = AdviceScope.start(request);
      }
      if (started != null) {
        started.end(socket, throwable);
      }
    }
  }

  public static class AdviceScope {
    @Nullable private final Context context;
    @Nullable private final Scope scope;
    private final JedisRequest request;

    private AdviceScope(@Nullable Context context, @Nullable Scope scope, JedisRequest request) {
      this.context = context;
      this.scope = scope;
      this.request = request;
    }

    @Nullable
    public static AdviceScope start(JedisRequest request) {
      if (JedisPipelineContext.capture(request)) {
        // A pipeline or transaction is active, so this command is captured and aggregated into the
        // batch span created at sync()/exec() rather than getting its own span.
        // Return a scope so method exit can capture the socket after sendCommand connects.
        return new AdviceScope(null, null, request);
      }
      if (JedisPipelineContext.inTransactionFraming()) {
        // MULTI/EXEC/DISCARD frame a batched transaction; they are represented by the MULTI batch
        // span rather than getting their own spans.
        return null;
      }
      Context parentContext = Context.current();
      if (!instrumenter().shouldStart(parentContext, request)) {
        return null;
      }
      Context context = instrumenter().start(parentContext, request);
      return new AdviceScope(context, context.makeCurrent(), request);
    }

    public void end(@Nullable Socket socket, @Nullable Throwable throwable) {
      if (scope != null) {
        scope.close();
      }
      try {
        // sendCommand may connect after start(), so capture the socket after the command is sent.
        request.setSocket(socket);
      } finally {
        if (context != null) {
          JedisRequestContext.endIfNotAttached(instrumenter(), context, request, throwable);
        }
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ConstructorAdvice {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This Connection connection,
        @Advice.FieldValue("socketFactory") JedisSocketFactory socketFactory,
        @Advice.Argument(value = 1, optional = true) @Nullable Object clientConfig) {
      setConnectionInfo(connection, socketFactory, clientConfig);
    }
  }

  @SuppressWarnings("unused")
  public static class ConnectAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static JedisConnectAttempt onEnter(
        @Advice.This Connection connection,
        @Advice.FieldValue("socketFactory") JedisSocketFactory socketFactory) {
      return socketFactory instanceof DefaultJedisSocketFactory && !connection.isConnected()
          ? new JedisConnectAttempt(connection, socketFactory)
          : null;
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Enter @Nullable JedisConnectAttempt attempt,
        @Advice.Thrown @Nullable Throwable throwable) {
      if (attempt != null) {
        attempt.close(throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class InitializationAdvice {
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static JedisRequestContext<JedisRequest> onEnter() {
      return JedisRequestContext.attachForConnectionInitialization();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable JedisRequestContext<JedisRequest> requestContext) {
      if (requestContext != null) {
        requestContext.detachAndEnd(throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ConnectionReplyAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static JedisRequestContext<JedisRequest> onEnter(@Advice.This Connection connection) {
      return JedisRequestContext.attachForConnectionReply(connection);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable JedisRequestContext<JedisRequest> requestContext) {
      if (requestContext != null) {
        requestContext.detachAndEnd(throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ManyResponseAdvice {
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This Connection connection,
        @Advice.Return @Nullable Object responses,
        @Advice.Thrown @Nullable Throwable throwable) {
      JedisRequestContext.completePipelineReplies(connection);
      JedisRequestContext.completeConnectionInitializationCommands(responses, throwable);
    }
  }

  @SuppressWarnings("unused")
  public static class TransactionResponseAdvice {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.This Connection connection) {
      JedisRequestContext.completeTransactionReplies(connection);
    }
  }

  @SuppressWarnings("unused")
  public static class SendCommandAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.This Connection connection,
        @Advice.FieldValue("socketFactory") JedisSocketFactory socketFactory,
        @Advice.Argument(0) CommandArguments command) {
      JedisRequest request = JedisRequest.create(connection, command);
      return socketFactory instanceof DefaultJedisSocketFactory && !connection.isConnected()
          ? new PendingSend(connection, request)
          : AdviceScope.start(request);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.FieldValue("socket") Socket socket,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(socket, throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class ExecuteCommandAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static JedisRequestContext<JedisRequest> onEnter() {
      return JedisRequestContext.attach();
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable JedisRequestContext<JedisRequest> requestContext) {
      if (requestContext != null) {
        requestContext.detachAndEnd(throwable);
      }
    }
  }
}
