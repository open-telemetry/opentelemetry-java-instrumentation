/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.awssdk.v2_2;

import static io.opentelemetry.javaagent.extension.matcher.AgentElementMatchers.hasClassesNamed;
import static net.bytebuddy.matcher.ElementMatchers.none;

import com.google.auto.service.AutoService;
import io.opentelemetry.instrumentation.awssdk.v2_2.internal.BedrockAgentRuntimeImpl;
import io.opentelemetry.javaagent.extension.instrumentation.InstrumentationModule;
import io.opentelemetry.javaagent.extension.instrumentation.TypeTransformer;
import net.bytebuddy.asm.Advice;
import net.bytebuddy.matcher.ElementMatcher;

@AutoService(InstrumentationModule.class)
public class BedrockAgentRuntimeInstrumentationModule extends AbstractAwsSdkInstrumentationModule {

  public BedrockAgentRuntimeInstrumentationModule() {
    super("aws-sdk-2.2", "aws-sdk-bedrock-agent-runtime", "aws-sdk");
  }

  @Override
  public ElementMatcher.Junction<ClassLoader> classLoaderMatcher() {
    // this instrumentation module targets software.amazon.awssdk:bedrockagentruntime
    return hasClassesNamed(
        "software.amazon.awssdk.services.bedrockagentruntime.BedrockAgentRuntimeAsyncClient");
  }

  @Override
  public void doTransform(TypeTransformer transformer) {
    transformer.applyAdviceToMethod(none(), getClass().getName() + "$RegisterAdvice");
  }

  @SuppressWarnings("unused")
  public static class RegisterAdvice {
    @Advice.OnMethodExit(inline = false)
    public static void onExit() {
      // using BedrockAgentRuntimeImpl class here to make sure it is available from
      // BedrockAgentRuntimeAccess (injected into app classloader) and checked by Muzzle
      throw new UnsupportedOperationException(
          BedrockAgentRuntimeImpl.class.getName()
              + " referencing for muzzle, should never be actually called");
    }
  }
}
