/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.awssdk.v2_2.internal.AwsSdkInstrumenterFactory;
import io.opentelemetry.instrumentation.awssdk.v2_2.internal.BedrockRuntimeImpl;
import io.opentelemetry.instrumentation.awssdk.v2_2.internal.Response;
import io.opentelemetry.instrumentation.awssdk.v2_2.internal.SqsCreateRequest;
import io.opentelemetry.instrumentation.awssdk.v2_2.internal.SqsImpl;
import io.opentelemetry.instrumentation.awssdk.v2_2.internal.SqsProcessRequest;
import io.opentelemetry.instrumentation.awssdk.v2_2.internal.SqsReceiveRequest;
import io.opentelemetry.instrumentation.awssdk.v2_2.internal.TracingExecutionInterceptor;
import io.opentelemetry.javaagent.tooling.muzzle.NoMuzzle;
import javax.annotation.Nullable;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;
import software.amazon.awssdk.services.sqs.SqsAsyncClient;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * Entrypoint to OpenTelemetry instrumentation of the AWS SDK. Register the {@link
 * ExecutionInterceptor} returned by {@link #createExecutionInterceptor()} with an SDK client to
 * have all requests traced.
 *
 * <p>Certain services additionally require instrumenting the SDK client directly:
 *
 * <ul>
 *   <li>SQSClient - {@link #instrument(SqsClient)}
 *   <li>SQSAsyncClient - {@link #instrument(SqsAsyncClient)}
 *   <li>BedrockRuntimeAsyncClient - {@link
 *       #instrumentBedrockRuntimeClient(BedrockRuntimeAsyncClient)}
 * </ul>
 *
 * <pre>{@code
 * DynamoDbClient dynamoDb = DynamoDbClient.builder()
 *     .overrideConfiguration(ClientOverrideConfiguration.builder()
 *         .addExecutionInterceptor(AwsSdkTelemetry.create(openTelemetry).createExecutionInterceptor())
 *         .build())
 *     .build();
 * }</pre>
 */
public class AwsSdkTelemetry {
  private final Instrumenter<ExecutionAttributes, Response> requestInstrumenter;
  private final Instrumenter<SqsReceiveRequest, Response> consumerReceiveInstrumenter;
  private final Instrumenter<SqsProcessRequest, Response> consumerProcessInstrumenter;
  private final Instrumenter<SqsCreateRequest, Void> producerCreateInstrumenter;
  private final Instrumenter<ExecutionAttributes, Response> producerInstrumenter;
  private final Instrumenter<ExecutionAttributes, Response> settleInstrumenter;
  private final Instrumenter<ExecutionAttributes, Response> dynamoDbInstrumenter;
  private final Instrumenter<ExecutionAttributes, Response> rdsDataInstrumenter;
  private final Instrumenter<ExecutionAttributes, Response> bedrockRuntimeInstrumenter;
  private final Instrumenter<ExecutionAttributes, Response> bedrockAgentRuntimeInstrumenter;
  private final Logger eventLogger;
  private final boolean captureExperimentalSpanAttributes;
  @Nullable private final TextMapPropagator messagingPropagator;
  private final boolean useXrayPropagator;
  private final boolean recordIndividualHttpError;
  private final boolean genAiCaptureMessageContent;
  private final boolean messageCreateSpansEnabled;

  /** Returns a new {@link AwsSdkTelemetry} configured with the given {@link OpenTelemetry}. */
  public static AwsSdkTelemetry create(OpenTelemetry openTelemetry) {
    return builder(openTelemetry).build();
  }

  /**
   * Returns a new {@link AwsSdkTelemetryBuilder} configured with the given {@link OpenTelemetry}.
   */
  public static AwsSdkTelemetryBuilder builder(OpenTelemetry openTelemetry) {
    return new AwsSdkTelemetryBuilder(openTelemetry);
  }

  AwsSdkTelemetry(
      OpenTelemetry openTelemetry,
      IncludeExclude headers,
      boolean captureExperimentalSpanAttributes,
      boolean useMessagingPropagator,
      boolean useXrayPropagator,
      boolean recordIndividualHttpError,
      boolean messagingReceiveInstrumentationEnabled,
      boolean genAiCaptureMessageContent,
      boolean messageCreateSpansEnabled) {
    this.useXrayPropagator = useXrayPropagator;
    this.messagingPropagator =
        useMessagingPropagator ? openTelemetry.getPropagators().getTextMapPropagator() : null;

    AwsSdkInstrumenterFactory instrumenterFactory =
        new AwsSdkInstrumenterFactory(
            openTelemetry,
            messagingPropagator,
            headers,
            captureExperimentalSpanAttributes,
            messagingReceiveInstrumentationEnabled,
            useXrayPropagator);

    this.requestInstrumenter = instrumenterFactory.requestInstrumenter();
    this.consumerReceiveInstrumenter = instrumenterFactory.consumerReceiveInstrumenter();
    this.consumerProcessInstrumenter = instrumenterFactory.consumerProcessInstrumenter();
    this.producerCreateInstrumenter = instrumenterFactory.producerCreateInstrumenter();
    this.producerInstrumenter = instrumenterFactory.producerInstrumenter();
    this.settleInstrumenter = instrumenterFactory.settleInstrumenter();
    this.dynamoDbInstrumenter = instrumenterFactory.dynamoDbInstrumenter();
    this.rdsDataInstrumenter = instrumenterFactory.rdsDataInstrumenter();
    this.bedrockRuntimeInstrumenter = instrumenterFactory.bedrockRuntimeInstrumenter();
    this.bedrockAgentRuntimeInstrumenter =
        instrumenterFactory.bedrockAgentRuntimeInstrumenter(genAiCaptureMessageContent);
    this.eventLogger = instrumenterFactory.eventLogger();
    this.captureExperimentalSpanAttributes = captureExperimentalSpanAttributes;
    this.recordIndividualHttpError = recordIndividualHttpError;
    this.genAiCaptureMessageContent = genAiCaptureMessageContent;
    this.messageCreateSpansEnabled = messageCreateSpansEnabled;
  }

  /**
   * Returns a new {@link ExecutionInterceptor} that can be used with methods like {@link
   * ClientOverrideConfiguration.Builder#addExecutionInterceptor(ExecutionInterceptor)}.
   */
  public ExecutionInterceptor createExecutionInterceptor() {
    return new TracingExecutionInterceptor(
        requestInstrumenter,
        consumerReceiveInstrumenter,
        consumerProcessInstrumenter,
        producerCreateInstrumenter,
        producerInstrumenter,
        settleInstrumenter,
        dynamoDbInstrumenter,
        rdsDataInstrumenter,
        bedrockRuntimeInstrumenter,
        bedrockAgentRuntimeInstrumenter,
        eventLogger,
        captureExperimentalSpanAttributes,
        messagingPropagator,
        useXrayPropagator,
        recordIndividualHttpError,
        genAiCaptureMessageContent,
        messageCreateSpansEnabled);
  }

  /** Returns an instrumented {@link SqsClient} based on the provided client. */
  @NoMuzzle
  public SqsClient instrument(SqsClient sqsClient) {
    return SqsImpl.wrap(sqsClient);
  }

  /** Returns an instrumented {@link SqsAsyncClient} based on the provided client. */
  @NoMuzzle
  public SqsAsyncClient instrument(SqsAsyncClient sqsClient) {
    return SqsImpl.wrap(sqsClient);
  }

  /** Returns an instrumented {@link BedrockRuntimeAsyncClient} based on the provided client. */
  @NoMuzzle
  public BedrockRuntimeAsyncClient instrumentBedrockRuntimeClient(
      BedrockRuntimeAsyncClient bedrockClient) {
    return BedrockRuntimeImpl.wrap(bedrockClient, eventLogger, genAiCaptureMessageContent);
  }
}
