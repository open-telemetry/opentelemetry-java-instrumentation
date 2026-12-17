/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.jaxrs.v3_0.cxf.v4_0;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.takesArguments;
import static io.opentelemetry.javaagent.instrumentation.jaxrs.v3_0.cxf.v4_0.CxfSingletons.instrumenter;
import static net.bytebuddy.matcher.ElementMatchers.named;

import io.opentelemetry.context.Context;
import io.opentelemetry.javaagent.extension.instrumentation.TypeInstrumentation;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import io.opentelemetry.javaagent.instrumentation.jaxrs.common.JaxrsConstants;
import io.opentelemetry.javaagent.instrumentation.jaxrs.common.v3_0.Jaxrs3HandlerData;
import io.opentelemetry.javaagent.instrumentation.jaxrs.common.v3_0.Jaxrs3RequestContextHelper;
import jakarta.ws.rs.container.ContainerRequestContext;
import java.lang.reflect.Method;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.description.type.TypeDescription;
import net.bytebuddy.matcher.ElementMatcher;
import org.apache.cxf.jaxrs.impl.AbstractRequestContextImpl;
import org.apache.cxf.jaxrs.model.MethodInvocationInfo;
import org.apache.cxf.jaxrs.model.OperationResourceInfo;
import org.apache.cxf.jaxrs.model.OperationResourceInfoStack;
import org.apache.cxf.message.Message;

/** Reports the selected resource when a CXF request filter aborts dispatch. */
class CxfRequestContextInstrumentation implements TypeInstrumentation {

  @Override
  public ElementMatcher<TypeDescription> typeMatcher() {
    return named("org.apache.cxf.jaxrs.impl.AbstractRequestContextImpl");
  }

  @Override
  public void transform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(
        named("abortWith").and(takesArguments(named("jakarta.ws.rs.core.Response"))),
        getClass().getName() + "$ContainerRequestContextAdvice");
  }

  @SuppressWarnings("unused")
  public static class ContainerRequestContextAdvice {

    @Advice.OnMethodExit(suppress = Throwable.class, inline = false)
    public static void onExit(@Advice.This AbstractRequestContextImpl requestContext) {

      // Run only on normal exit because CXF rejects abortWith in response filters.
      if (requestContext.getProperty(JaxrsConstants.ABORT_HANDLED) != null
          || !(requestContext instanceof ContainerRequestContext)) {
        return;
      }

      Message message = requestContext.getMessage();
      OperationResourceInfoStack resourceInfoStack = message.get(OperationResourceInfoStack.class);
      if (resourceInfoStack == null || resourceInfoStack.isEmpty()) {
        return;
      }

      MethodInvocationInfo invocationInfo = resourceInfoStack.peek();
      OperationResourceInfo operation = invocationInfo.getMethodInfo();
      Method method = operation.getMethodToInvoke();
      Class<?> resourceClass = invocationInfo.getRealClass();
      Jaxrs3HandlerData handlerData = new Jaxrs3HandlerData(resourceClass, method);
      Context context =
          Jaxrs3RequestContextHelper.createOrUpdateAbortSpan(
              instrumenter(), (ContainerRequestContext) requestContext, handlerData);
      if (context != null) {
        instrumenter().end(context, handlerData, null, null);
      }
    }
  }
}
