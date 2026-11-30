/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jedis.v2_0;

import static io.opentelemetry.javaagent.instrumentation.jedis.v2_0.JedisSingletons.currentCommandContext;
import static io.opentelemetry.javaagent.instrumentation.jedis.v2_0.JedisSingletons.instrumenter;
import static java.util.Arrays.asList;
import static net.bytebuddy.matcher.ElementMatchers.is;
import static net.bytebuddy.matcher.ElementMatchers.isConstructor;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.namedOneOf;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;
import static net.bytebuddy.matcher.ElementMatchers.takesArguments;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.jedis.common.JedisRequestContext;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.implementation.bytecode.assign.Assigner;
import net.bytebuddy.matcher.ElementMatcher;
import redis.clients.jedis.Connection;
import redis.clients.jedis.Protocol;

class JedisConnectionInstrumentation implements TypeInstrumentation {
  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("redis.clients.jedis.Connection");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(isConstructor(), getClass().getName() + "$CaptureTargetAdvice");
    transformer.applyAdviceToMethod(
        namedOneOf("setHost", "setPort").and(takesArguments(1)),
        getClass().getName() + "$CaptureTargetAdvice");

    transformer.applyAdviceToMethod(
        named("sendCommand")
            .and(takesArguments(1))
            .and(
                takesArgument(
                    0,
                    // Jedis 2.7.1 and 2.7.2 use ProtocolCommand in sendCommand signatures.
                    namedOneOf(
                        "redis.clients.jedis.Protocol$Command",
                        "redis.clients.jedis.ProtocolCommand"))),
        getClass().getName() + "$SendCommandNoArgsAdvice");
    transformer.applyAdviceToMethod(
        named("sendCommand")
            .and(takesArguments(2))
            .and(
                takesArgument(
                    0,
                    // Jedis 2.7.1 and 2.7.2 use ProtocolCommand in sendCommand signatures.
                    namedOneOf(
                        "redis.clients.jedis.Protocol$Command",
                        "redis.clients.jedis.ProtocolCommand")))
            .and(takesArgument(1, is(byte[][].class))),
        getClass().getName() + "$SendCommandWithArgsAdvice");

    transformer.applyAdviceToMethod(
        namedOneOf(
                "getOne",
                "getBulkReply",
                "getStatusCodeReply",
                "getIntegerReply",
                "getBinaryBulkReply",
                "getBinaryMultiBulkReply",
                "getRawObjectMultiBulkReply",
                "getIntegerMultiBulkReply")
            .and(takesArguments(0)),
        getClass().getName() + "$ConnectionReplyAdvice");
    transformer.applyAdviceToMethod(
        named("getAll").and(takesArguments(1)), getClass().getName() + "$ConnectionReplyAdvice");
    transformer.applyAdviceToMethod(
        named("getAll").and(takesArguments(0)), getClass().getName() + "$PipelineReplyAdvice");
    transformer.applyAdviceToMethod(
        named("getObjectMultiBulkReply").and(takesArguments(0)),
        getClass().getName() + "$TransactionReplyAdvice");
  }

  @SuppressWarnings("unused")
  public static class CaptureTargetAdvice {
    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.This Connection connection) {
      JedisSingletons.captureConnectionTarget(connection);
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
  public static class PipelineReplyAdvice {
    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.This Connection connection) {
      JedisRequestContext.completePipelineReplies(connection);
    }
  }

  @SuppressWarnings("unused")
  public static class TransactionReplyAdvice {
    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static JedisRequestContext<JedisRequest> onEnter(@Advice.This Connection connection) {
      return JedisRequestContext.attachForConnectionReply(connection);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void onExit(
        @Advice.This Connection connection,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable JedisRequestContext<JedisRequest> requestContext) {
      JedisRequestContext.completeTransactionReplies(connection);
      if (requestContext != null) {
        requestContext.detachAndEnd(throwable);
      }
    }
  }

  public static class SendCommandState {
    private static final String CONNECTION_HEALTH_CHECK_COMMAND = Protocol.Command.PING.name();

    @Nullable private final AdviceScope adviceScope;
    private final JedisRequest request;
    @Nullable private final JedisClusterCommandContext clusterCommandContext;

    private SendCommandState(
        @Nullable AdviceScope adviceScope,
        JedisRequest request,
        @Nullable JedisClusterCommandContext clusterCommandContext) {
      this.adviceScope = adviceScope;
      this.request = request;
      this.clusterCommandContext = clusterCommandContext;
    }

    @Nullable
    public static SendCommandState start(JedisRequest request) {
      if (JedisPipelineContext.capture(request)) {
        // Keep the request until method exit so its post-send peer snapshot is available to the
        // batch span created at sync()/exec().
        return new SendCommandState(null, request, null);
      }
      if (JedisPipelineContext.inTransactionFraming()) {
        // MULTI/EXEC/DISCARD frame a batched transaction; they are represented by the MULTI batch
        // span rather than getting their own spans. Keep the request until method exit so a
        // connected EXEC socket observed at method exit can become the transaction's last peer.
        return new SendCommandState(null, request, null);
      }
      Context parentContext = Context.current();
      JedisClusterCommandContext clusterCommandContext = currentCommandContext().get();
      if (clusterCommandContext != null) {
        if (clusterCommandContext.isAcquiringConnection()) {
          if (CONNECTION_HEALTH_CHECK_COMMAND.equals(request.getOperationName())) {
            // Jedis checks a pooled cluster connection with PING before handing it out. The
            // health check is part of connection acquisition, not a separate operation.
            return null;
          }
          // A missing slot can refresh the slot cache while the cluster command is executing. The
          // refresh commands are operations of their own rather than attempts of the cluster
          // command.
          clusterCommandContext = null;
        } else if (clusterCommandContext.isExecuting()
            && clusterCommandContext.matchesCapturedRequest(request)) {
          // A retry or a redirection re-sends the same command to another node, so it updates the
          // peer of the span already started for this cluster command instead of adding one.
          return new SendCommandState(null, request, clusterCommandContext);
        } else if (!clusterCommandContext.isExecuting() || clusterCommandContext.hasRequest()) {
          // Slot cache refreshes and ASKING redirections are sent around the cluster command rather
          // than by it, so they get their own spans.
          clusterCommandContext = null;
        }
      }
      if (!instrumenter().shouldStart(parentContext, request)) {
        return null;
      }
      Context context = instrumenter().start(parentContext, request);
      return new SendCommandState(new AdviceScope(context), request, clusterCommandContext);
    }

    public void end(@Nullable Throwable throwable) {
      if (adviceScope != null) {
        adviceScope.end(request, clusterCommandContext, throwable);
      } else {
        complete(null, request, clusterCommandContext, throwable);
      }
    }

    private static void complete(
        @Nullable Context context,
        JedisRequest request,
        @Nullable JedisClusterCommandContext clusterCommandContext,
        @Nullable Throwable throwable) {
      try {
        request.capturePeerAddress();
        JedisPipelineContext.captureTransactionFramingPeer(request);
      } finally {
        if (clusterCommandContext != null) {
          clusterCommandContext.capture(context, request);
        } else if (context != null) {
          JedisRequestContext.endIfNotAttached(instrumenter(), context, request, throwable);
        }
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

    public void end(
        JedisRequest request,
        @Nullable JedisClusterCommandContext clusterCommandContext,
        @Nullable Throwable throwable) {
      scope.close();
      SendCommandState.complete(context, request, clusterCommandContext, throwable);
    }
  }

  @SuppressWarnings("unused")
  public static class SendCommandNoArgsAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static SendCommandState onEnter(
        @Advice.This Connection connection,
        @Advice.Argument(value = 0, typing = Assigner.Typing.DYNAMIC) Protocol.Command command) {
      JedisRequest request = JedisRequest.create(connection, command);
      return SendCommandState.start(request);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable SendCommandState state) {
      if (state != null) {
        state.end(throwable);
      }
    }
  }

  @SuppressWarnings("unused")
  public static class SendCommandWithArgsAdvice {

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static SendCommandState onEnter(
        @Advice.This Connection connection,
        @Advice.Argument(value = 0, typing = Assigner.Typing.DYNAMIC) Protocol.Command command,
        @Advice.Argument(1) byte[][] args) {
      JedisRequest request = JedisRequest.create(connection, command, asList(args));
      return SendCommandState.start(request);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable SendCommandState state) {
      if (state != null) {
        state.end(throwable);
      }
    }
  }
}
