/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v4_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static io.opentelemetry.javaagent.instrumentation.jedis.v4_0.JedisSingletons.instrumenter;
import static io.opentelemetry.javaagent.instrumentation.jedis.v4_0.JedisSingletons.setConnectionInfo;
import static java.util.Arrays.asList;
import static net.bytebuddy.matcher.ElementMatchers.is;
import static net.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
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
import redis.clients.jedis.JedisSocketFactory;
import redis.clients.jedis.commands.ProtocolCommand;

class JedisConnectionInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("redis.clients.jedis.Connection");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(isConstructor(), getClass().getName() + "$ConstructorAdvice");

    transformer.applyAdviceToMethod(
        named("sendCommand").and(takesArguments(named("redis.clients.jedis.CommandArguments"))),
        getClass().getName() + "$SendCommand2Advice");

    transformer.applyAdviceToMethod(
        named("sendCommand")
            .and(
                takesArguments(
                    named("redis.clients.jedis.commands.ProtocolCommand"), is(byte[][].class))),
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

  public static class SendCommandState {
    @Nullable private final AdviceScope adviceScope;
    private final JedisRequest request;

    private SendCommandState(@Nullable AdviceScope adviceScope, JedisRequest request) {
      this.adviceScope = adviceScope;
      this.request = request;
    }

    @Nullable
    public static SendCommandState start(JedisRequest request) {
      if (JedisPipelineContext.capture(request)) {
        // A pipeline or transaction is active, so this command is captured and aggregated into the
        // batch span created at sync()/exec() rather than getting its own span.
        // Keep the request so method exit can capture the socket after sendCommand connects.
        return new SendCommandState(null, request);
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
      return new SendCommandState(new AdviceScope(context), request);
    }

    public void end(@Nullable Socket socket, @Nullable Throwable throwable) {
      // sendCommand may connect after start(), so capture the socket after the command is sent.
      request.setSocket(socket);
      if (adviceScope != null) {
        adviceScope.end(request, throwable);
      }
    }
  }

  public static class AdviceScope {
    private final Context context;
    private final Scope scope;

    private AdviceScope(Context context) {
      this.context = context;
      this.scope = context.makeCurrent();
    }

    public void end(JedisRequest request, @Nullable Throwable throwable) {
      scope.close();
      JedisRequestContext.endIfNotAttached(instrumenter(), context, request, throwable);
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
    public static SendCommandState onEnter(
        @Advice.This Connection connection,
        @Advice.Argument(0) ProtocolCommand command,
        @Advice.Argument(1) byte[][] args) {
      return SendCommandState.start(JedisRequest.create(connection, command, asList(args)));
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.FieldValue("socket") Socket socket,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable SendCommandState state) {
      if (state != null) {
        state.end(socket, throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class SendCommand2Advice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static SendCommandState onEnter(
        @Advice.This Connection connection, @Advice.Argument(0) CommandArguments command) {
      return SendCommandState.start(JedisRequest.create(connection, command));
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.FieldValue("socket") Socket socket,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable SendCommandState state) {
      if (state != null) {
        state.end(socket, throwable);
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
