/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.awslambdaevents.v2_2;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.implementsInterface;
import static io.opentelemetry.javaagent.instrumentation.awslambdaevents.v2_2.AwsLambdaSingletons.FLUSH_TIMEOUT;
import static io.opentelemetry.javaagent.instrumentation.awslambdaevents.v2_2.AwsLambdaSingletons.eventInstrumenter;
import static io.opentelemetry.javaagent.instrumentation.awslambdaevents.v2_2.AwsLambdaSingletons.functionInstrumenter;
import static java.util.Collections.emptyMap;
import static java.util.concurrent.TimeUnit.NANOSECONDS;
import static net.bytebuddy.matcher.ElementMatchers.isPublic;
import static net.bytebuddy.matcher.ElementMatchers.named;
import static net.bytebuddy.matcher.ElementMatchers.takesArgument;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.events.APIGatewayProxyRequestEvent;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;
import io.opentelemetry.context.Scope;
import io.opentelemetry.instrumentation.awslambdacore.v1_0.AwsLambdaRequest;
import io.opentelemetry.instrumentation.awslambdacore.v1_0.internal.MapUtils;
import io.opentelemetry.instrumentation.awslambdaevents.common.v2_2.internal.SqsProcessingSelection;
import io.opentelemetry.javaagent.bootstrap.OpenTelemetrySdkAccess;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import java.util.Map;
import javax.annotation.Nullable;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.implementation.bytecode.assign.Assigner.Typing;
import net.bytebuddy.matcher.ElementMatcher;

class AwsLambdaRequestHandlerInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<ClassLoader> classLoaderOptimization() {
    return hasClassesNamed("com.amazonaws.services.lambda.runtime.RequestHandler");
  }

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return implementsInterface(named("com.amazonaws.services.lambda.runtime.RequestHandler"));
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        isPublic()
            .and(named("handleRequest"))
            .and(takesArgument(1, named("com.amazonaws.services.lambda.runtime.Context"))),
        getClass().getName() + "$HandleRequestAdvice");
  }

  @SuppressWarnings("unused")
  public static class HandleRequestAdvice {

    public static class AdviceScope {
      private final AwsLambdaRequest lambdaRequest;
      @Nullable private final Scope functionScope;
      @Nullable private final io.opentelemetry.context.Context functionContext;
      @Nullable private final Scope eventScope;
      @Nullable private final io.opentelemetry.context.Context eventContext;

      private AdviceScope(
          AwsLambdaRequest lambdaRequest,
          @Nullable io.opentelemetry.context.Context functionContext,
          @Nullable Scope functionScope,
          @Nullable io.opentelemetry.context.Context eventContext,
          @Nullable Scope eventScope) {
        this.lambdaRequest = lambdaRequest;
        this.functionContext = functionContext;
        this.functionScope = functionScope;
        this.eventContext = eventContext;
        this.eventScope = eventScope;
      }

      @Nullable
      public static AdviceScope start(Object arg, Context context) {

        Map<String, String> headers = emptyMap();
        if (arg instanceof APIGatewayProxyRequestEvent) {
          headers = MapUtils.lowercaseMap(((APIGatewayProxyRequestEvent) arg).getHeaders());
        }
        AwsLambdaRequest lambdaRequest = AwsLambdaRequest.create(context, arg, headers);
        io.opentelemetry.context.Context ambientContext =
            io.opentelemetry.context.Context.current();

        io.opentelemetry.context.Context functionContext = null;
        Scope functionScope = null;
        boolean processingSelectionPresent =
            arg instanceof SQSEvent && SqsProcessingSelection.isPresent(ambientContext);
        if (!processingSelectionPresent) {
          io.opentelemetry.context.Context parentContext =
              functionInstrumenter().extract(lambdaRequest);
          if (functionInstrumenter().shouldStart(parentContext, lambdaRequest)) {
            functionContext = functionInstrumenter().start(parentContext, lambdaRequest);
            functionScope = functionContext.makeCurrent();
          }
        }

        io.opentelemetry.context.Context eventContext = null;
        Scope eventScope = null;
        if (arg instanceof SQSEvent) {
          SQSEvent sqsEvent = (SQSEvent) arg;
          boolean processingSelected = SqsProcessingSelection.isSelected(ambientContext, sqsEvent);
          io.opentelemetry.context.Context eventParentContext =
              functionContext != null ? functionContext : ambientContext;
          if (!processingSelected
              && eventInstrumenter().shouldStart(eventParentContext, sqsEvent)) {
            io.opentelemetry.context.Context selectedContext =
                SqsProcessingSelection.select(eventParentContext, sqsEvent);
            eventContext = eventInstrumenter().start(selectedContext, sqsEvent);
            eventScope = eventContext.makeCurrent();
          }
        }
        if (functionContext == null && eventContext == null) {
          return null;
        }
        return new AdviceScope(
            lambdaRequest, functionContext, functionScope, eventContext, eventScope);
      }

      public void end(Object arg, @Nullable Object result, @Nullable Throwable throwable) {
        if (eventScope != null) {
          eventScope.close();
        }
        if (functionScope != null) {
          functionScope.close();
        }
        if (eventScope != null) {
          eventInstrumenter().end(eventContext, (SQSEvent) arg, null, throwable);
        }
        if (functionScope != null && functionContext != null) {
          functionInstrumenter().end(functionContext, lambdaRequest, result, throwable);
        }
        OpenTelemetrySdkAccess.forceFlush(FLUSH_TIMEOUT.toNanos(), NANOSECONDS);
      }
    }

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static AdviceScope onEnter(
        @Advice.Argument(value = 0, typing = Typing.DYNAMIC) Object arg,
        @Advice.Argument(1) Context context) {
      return AdviceScope.start(arg, context);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Argument(value = 0, typing = Typing.DYNAMIC) Object arg,
        @Advice.Return(typing = Typing.DYNAMIC) @Nullable Object result,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable AdviceScope adviceScope) {
      if (adviceScope != null) {
        adviceScope.end(arg, result, throwable);
      }
    }
  }
}
