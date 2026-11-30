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

    public static class InvocationState {
      @Nullable private final FunctionAdviceScope functionScope;
      @Nullable private final EventAdviceScope eventScope;

      private InvocationState(
          @Nullable FunctionAdviceScope functionScope, @Nullable EventAdviceScope eventScope) {
        this.functionScope = functionScope;
        this.eventScope = eventScope;
      }

      @Nullable
      public static InvocationState start(Object arg, Context context) {

        Map<String, String> headers = emptyMap();
        if (arg instanceof APIGatewayProxyRequestEvent) {
          headers = MapUtils.lowercaseMap(((APIGatewayProxyRequestEvent) arg).getHeaders());
        }
        AwsLambdaRequest lambdaRequest = AwsLambdaRequest.create(context, arg, headers);
        io.opentelemetry.context.Context ambientContext =
            io.opentelemetry.context.Context.current();

        FunctionAdviceScope functionScope = null;
        boolean processingSelectionPresent =
            arg instanceof SQSEvent && SqsProcessingSelection.isPresent(ambientContext);
        if (!processingSelectionPresent) {
          io.opentelemetry.context.Context parentContext =
              functionInstrumenter().extract(lambdaRequest);
          if (functionInstrumenter().shouldStart(parentContext, lambdaRequest)) {
            functionScope =
                new FunctionAdviceScope(
                    lambdaRequest, functionInstrumenter().start(parentContext, lambdaRequest));
          }
        }

        EventAdviceScope eventScope = null;
        if (arg instanceof SQSEvent) {
          SQSEvent sqsEvent = (SQSEvent) arg;
          boolean processingSelected = SqsProcessingSelection.isSelected(ambientContext, sqsEvent);
          io.opentelemetry.context.Context eventParentContext =
              functionScope != null ? functionScope.context : ambientContext;
          if (!processingSelected && eventInstrumenter().shouldStart(eventParentContext, sqsEvent)) {
            io.opentelemetry.context.Context selectedContext =
                SqsProcessingSelection.select(eventParentContext, sqsEvent);
            eventScope = new EventAdviceScope(eventInstrumenter().start(selectedContext, sqsEvent));
          }
        }
        if (functionScope == null && eventScope == null) {
          return null;
        }
        return new InvocationState(functionScope, eventScope);
      }

      public void end(Object arg, @Nullable Object result, @Nullable Throwable throwable) {
        if (eventScope != null) {
          eventScope.end((SQSEvent) arg, throwable);
        }
        if (functionScope != null) {
          functionScope.end(result, throwable);
        }
        OpenTelemetrySdkAccess.forceFlush(FLUSH_TIMEOUT.toNanos(), NANOSECONDS);
      }
    }

    public static class FunctionAdviceScope {
      private final AwsLambdaRequest request;
      private final io.opentelemetry.context.Context context;
      private final Scope scope;

      private FunctionAdviceScope(AwsLambdaRequest request, io.opentelemetry.context.Context context) {
        this.request = request;
        this.context = context;
        this.scope = context.makeCurrent();
      }

      public void end(@Nullable Object result, @Nullable Throwable throwable) {
        scope.close();
        functionInstrumenter().end(context, request, result, throwable);
      }
    }

    public static class EventAdviceScope {
      private final io.opentelemetry.context.Context context;
      private final Scope scope;

      private EventAdviceScope(io.opentelemetry.context.Context context) {
        this.context = context;
        this.scope = context.makeCurrent();
      }

      public void end(SQSEvent event, @Nullable Throwable throwable) {
        scope.close();
        eventInstrumenter().end(context, event, null, throwable);
      }
    }

    @Nullable
    @Advice.OnMethodEnter(suppress = Throwable.class, inline = false)
    public static InvocationState onEnter(
        @Advice.Argument(value = 0, typing = Typing.DYNAMIC) Object arg,
        @Advice.Argument(1) Context context) {
      return InvocationState.start(arg, context);
    }

    @Advice.OnMethodExit(onThrowable = Throwable.class, suppress = Throwable.class, inline = false)
    public static void stopSpan(
        @Advice.Argument(value = 0, typing = Typing.DYNAMIC) Object arg,
        @Advice.Return(typing = Typing.DYNAMIC) @Nullable Object result,
        @Advice.Thrown @Nullable Throwable throwable,
        @Advice.Enter @Nullable InvocationState state) {
      if (state != null) {
        state.end(arg, result, throwable);
      }
    }
  }
}
