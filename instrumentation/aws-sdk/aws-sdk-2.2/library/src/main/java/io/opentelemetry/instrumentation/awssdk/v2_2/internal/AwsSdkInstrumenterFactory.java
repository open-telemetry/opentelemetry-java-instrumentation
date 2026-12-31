/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.instrumentation.awssdk.v2_2.internal;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.DbExceptionEventExtractors.setDbClientExceptionEventExtractor;
import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiExceptionEventExtractors.setGenAiClientInferenceExceptionEventExtractor;
import static io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiExceptionEventExtractors.setGenAiClientInvokeAgentExceptionEventExtractor;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingExceptionEventExtractors.setMessagingProcessExceptionEventExtractor;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingExceptionEventExtractors.setMessagingReceiveExceptionEventExtractor;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingExceptionEventExtractors.setMessagingSendExceptionEventExtractor;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingExceptionEventExtractors.setMessagingSettleExceptionEventExtractor;
import static java.util.Arrays.asList;
import static java.util.Collections.singletonList;

import io.opentelemetry.api.OpenTelemetry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.common.Attributes;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.logs.Logger;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.ContextKey;
import io.opentelemetry.context.propagation.TextMapPropagator;
import io.opentelemetry.instrumentation.api.config.IncludeExclude;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.DbClientSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.SqlClientAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.DbSchemaUrls;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAgentAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAgentSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiClientAgentMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiClientMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.GenAiSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.genai.internal.GenAiSchemaUrls;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingAttributesGetter;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingConsumerMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingProcessMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingProducerMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingSpanKindExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingProcessContextCustomizer;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingSchemaUrls;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.OperationListener;
import io.opentelemetry.instrumentation.api.instrumenter.OperationMetrics;
import io.opentelemetry.instrumentation.api.instrumenter.SpanKindExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;
import io.opentelemetry.instrumentation.api.semconv.http.HttpClientAttributesExtractor;
import io.opentelemetry.instrumentation.api.semconv.network.ServerAttributesExtractor;
import io.opentelemetry.semconv.SchemaUrls;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import software.amazon.awssdk.core.SdkRequest;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.SdkExecutionAttribute;

/**
 * This class is internal and is hence not for public use. Its APIs are unstable and can change at
 * any time.
 */
public final class AwsSdkInstrumenterFactory {
  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.aws-sdk-2.2";

  // messaging.operation.name values, named after the SQS API operations
  private static final String SEND_OPERATION_NAME = "send";
  private static final String CREATE_OPERATION_NAME = "create";
  private static final String RECEIVE_OPERATION_NAME = "receive";
  private static final String PROCESS_OPERATION_NAME = "process";
  private static final String DELETE_OPERATION_NAME = "delete";

  // copied from MessagingIncubatingAttributes
  private static final AttributeKey<String> MESSAGING_MESSAGE_ID =
      stringKey("messaging.message.id");
  private static final ContextKey<Context> PROCESS_METRICS_CONTEXT =
      ContextKey.named("opentelemetry-aws-sqs-process-metrics-context");
  private static final ContextKey<Boolean> DELIVERY_CLAIMED =
      ContextKey.named("opentelemetry-aws-sqs-delivery-claimed");
  private static final OperationMetrics processMetrics =
      meter -> processMetricsListener(MessagingProcessMetrics.get().create(meter));
  private static final OperationMetrics consumedMessagesMetrics =
      meter ->
          deliveryAccountingListener(MessagingConsumerMetrics.getConsumedMessages().create(meter));

  private static OperationListener processMetricsListener(OperationListener delegate) {
    return new OperationListener() {
      @Override
      public Context onStart(Context context, Attributes startAttributes, long startNanos) {
        Context metricsContext =
            delegate.onStart(
                Context.root().with(Span.fromContext(context)), startAttributes, startNanos);
        return context.with(PROCESS_METRICS_CONTEXT, metricsContext);
      }

      @Override
      public void onEnd(Context context, Attributes endAttributes, long endNanos) {
        Context metricsContext = context.get(PROCESS_METRICS_CONTEXT);
        if (metricsContext != null) {
          delegate.onEnd(metricsContext, endAttributes, endNanos);
        }
      }
    };
  }

  private static OperationListener deliveryAccountingListener(OperationListener delegate) {
    return new OperationListener() {
      @Override
      public Context onStart(Context context, Attributes startAttributes, long startNanos) {
        return Boolean.TRUE.equals(context.get(DELIVERY_CLAIMED))
            ? delegate.onStart(context, startAttributes, startNanos)
            : context;
      }

      @Override
      public void onEnd(Context context, Attributes endAttributes, long endNanos) {
        if (Boolean.TRUE.equals(context.get(DELIVERY_CLAIMED))) {
          delegate.onEnd(context, endAttributes, endNanos);
        }
      }
    };
  }

  private static final AwsSdkExperimentalAttributesExtractor experimentalAttributesExtractor =
      new AwsSdkExperimentalAttributesExtractor();

  private static final AwsSdkHttpAttributesGetter httpAttributesGetter =
      new AwsSdkHttpAttributesGetter();
  private static final AttributesExtractor<ExecutionAttributes, Response> httpAttributesExtractor =
      HttpClientAttributesExtractor.create(httpAttributesGetter);
  private static final AttributesExtractor<ExecutionAttributes, Response>
      lateServerAttributesExtractor =
          new AttributesExtractor<ExecutionAttributes, Response>() {
            private final AttributesExtractor<ExecutionAttributes, Response> delegate =
                ServerAttributesExtractor.create(httpAttributesGetter);

            @Override
            public void onStart(
                AttributesBuilder attributes, Context context, ExecutionAttributes request) {}

            @Override
            public void onEnd(
                AttributesBuilder attributes,
                Context context,
                ExecutionAttributes request,
                @Nullable Response response,
                @Nullable Throwable error) {
              // The finalized HTTP request is not available when the producer instrumenter starts.
              delegate.onStart(attributes, context, request);
            }
          };

  private static final AttributesExtractor<ExecutionAttributes, Response>
      httpClientSuppressionAttributesExtractor =
          new AwsSdkHttpClientSuppressionAttributesExtractor();

  private static final AttributesExtractor<ExecutionAttributes, Response>
      awsSdkAttributesExtractor = new AwsSdkAttributesExtractor();

  private final List<AttributesExtractor<ExecutionAttributes, Response>>
      defaultAttributesExtractors =
          asList(awsSdkAttributesExtractor, httpClientSuppressionAttributesExtractor);

  private final List<AttributesExtractor<ExecutionAttributes, Response>>
      extendedAttributesExtractors =
          asList(
              awsSdkAttributesExtractor,
              experimentalAttributesExtractor,
              httpClientSuppressionAttributesExtractor);

  private final List<AttributesExtractor<ExecutionAttributes, Response>>
      defaultConsumerAttributesExtractors =
          asList(awsSdkAttributesExtractor, httpAttributesExtractor);

  private final List<AttributesExtractor<ExecutionAttributes, Response>>
      extendedConsumerAttributesExtractors =
          asList(
              awsSdkAttributesExtractor, httpAttributesExtractor, experimentalAttributesExtractor);

  private final OpenTelemetry openTelemetry;
  @Nullable private final TextMapPropagator messagingPropagator;
  private final IncludeExclude headers;
  private final boolean captureExperimentalSpanAttributes;
  private final boolean messagingReceiveInstrumentationEnabled;
  private final boolean useXrayPropagator;

  public AwsSdkInstrumenterFactory(
      OpenTelemetry openTelemetry,
      @Nullable TextMapPropagator messagingPropagator,
      IncludeExclude headers,
      boolean captureExperimentalSpanAttributes,
      boolean messagingReceiveInstrumentationEnabled,
      boolean useXrayPropagator) {
    this.openTelemetry = openTelemetry;
    this.messagingPropagator = messagingPropagator;
    this.headers = headers;
    this.captureExperimentalSpanAttributes = captureExperimentalSpanAttributes;
    this.messagingReceiveInstrumentationEnabled = messagingReceiveInstrumentationEnabled;
    this.useXrayPropagator = useXrayPropagator;
  }

  static AttributesExtractor<ExecutionAttributes, Response> getHttpAttributesExtractor() {
    return httpAttributesExtractor;
  }

  public Instrumenter<ExecutionAttributes, Response> requestInstrumenter() {
    return createInstrumenter(
        openTelemetry,
        AwsSdkInstrumenterFactory::spanName,
        SpanKindExtractor.alwaysClient(),
        attributesExtractors(),
        builder -> {},
        true);
  }

  private List<AttributesExtractor<ExecutionAttributes, Response>> attributesExtractors() {
    return captureExperimentalSpanAttributes
        ? extendedAttributesExtractors
        : defaultAttributesExtractors;
  }

  private List<AttributesExtractor<ExecutionAttributes, Response>>
      attributesExtractorsWithLateServerAttributes() {
    List<AttributesExtractor<ExecutionAttributes, Response>> extractors =
        new ArrayList<>(attributesExtractors());
    extractors.add(lateServerAttributesExtractor);
    return extractors;
  }

  private List<AttributesExtractor<ExecutionAttributes, Response>> consumerAttributesExtractors() {
    return captureExperimentalSpanAttributes
        ? extendedConsumerAttributesExtractors
        : defaultConsumerAttributesExtractors;
  }

  private <REQUEST, RESPONSE> AttributesExtractor<REQUEST, RESPONSE> messagingAttributesExtractor(
      MessagingAttributesGetter<REQUEST, RESPONSE> getter,
      MessagingOperationType operationType,
      String operationName) {
    return MessagingAttributesExtractor.builder(getter, operationType, operationName)
        .setHeaders(headers)
        .build();
  }

  public Instrumenter<SqsReceiveRequest, Response> consumerReceiveInstrumenter() {
    MessagingOperationType operationType = MessagingOperationType.RECEIVE;
    SqsReceiveRequestAttributesGetter getter = new SqsReceiveRequestAttributesGetter();
    AttributesExtractor<SqsReceiveRequest, Response> messagingAttributeExtractor =
        messagingAttributesExtractor(getter, operationType, RECEIVE_OPERATION_NAME);

    return createInstrumenter(
        openTelemetry,
        MessagingSpanNameExtractor.create(getter, operationType, RECEIVE_OPERATION_NAME),
        MessagingSpanKindExtractor.create(operationType),
        toSqsRequestExtractors(consumerAttributesExtractors()),
        singletonList(messagingAttributeExtractor),
        builder -> {
          builder.addOperationMetrics(MessagingConsumerMetrics.get());
          builder.setSchemaUrl(MessagingSchemaUrls.SCHEMA_URL);
          setMessagingReceiveExceptionEventExtractor(builder);
          builder.addSpanLinksExtractor((spanLinks, parentContext, request) -> {
            for (SqsMessage message : request.getMessages()) {
              SpanContext spanContext =
                  Span.fromContext(message.getCreationContext()).getSpanContext();
              spanLinks.addLink(spanContext, messageLinkAttributes(message));
            }
          });
        },
        messagingReceiveInstrumentationEnabled);
  }

  public Instrumenter<SqsProcessRequest, Response> consumerProcessInstrumenter() {
    MessagingOperationType operationType = MessagingOperationType.PROCESS;
    SqsProcessRequestAttributesGetter getter = new SqsProcessRequestAttributesGetter();

    InstrumenterBuilder<SqsProcessRequest, Response> builder =
        Instrumenter.<SqsProcessRequest, Response>builder(
                openTelemetry,
                INSTRUMENTATION_NAME,
                MessagingSpanNameExtractor.create(getter, operationType, PROCESS_OPERATION_NAME))
            .addAttributesExtractors(toSqsRequestExtractors(consumerAttributesExtractors()))
            .addAttributesExtractor(
                messagingAttributesExtractor(getter, operationType, PROCESS_OPERATION_NAME))
            .addOperationMetrics(processMetrics)
            .setSchemaUrl(MessagingSchemaUrls.SCHEMA_URL);
    if (!messagingReceiveInstrumentationEnabled) {
      builder.addContextCustomizer((context, request, startAttributes) ->
          context.with(DELIVERY_CLAIMED, request.getMessage().claimDelivery()));
      builder.addOperationMetrics(consumedMessagesMetrics);
    }
    setMessagingProcessExceptionEventExtractor(builder);

    builder.addSpanLinksExtractor((spanLinks, parentContext, request) -> {
      // getCreationContext() extracts against a root context, so it is either a valid
      // creation context or an invalid one; in particular it can never pick up the ambient
      // span. the creation context is linked even when it ends up being this span's parent,
      // which happens when there is no ambient span, because semconv asks for a link to the
      // creation context for every message the span accounts for
      //
      // the link carries no messaging.message.id: a process span accounts for a single
      // message, so that attribute belongs on the span itself, where it already is
      SpanContext creationSpanContext =
          Span.fromContext(request.getMessage().getCreationContext()).getSpanContext();
      spanLinks.addLink(creationSpanContext);
    });
    builder.addContextCustomizer(
        MessagingProcessContextCustomizer.create((parentContext, request) ->
            SqsParentContext.ofMessage(
                parentContext, request.getMessage(), messagingPropagator, useXrayPropagator)));
    return builder.buildInstrumenter(SpanKindExtractor.alwaysConsumer());
  }

  private static Attributes messageLinkAttributes(SqsMessage message) {
    return Attributes.of(MESSAGING_MESSAGE_ID, message.getMessageId());
  }

  private static List<AttributesExtractor<AbstractSqsRequest, Response>> toSqsRequestExtractors(
      List<AttributesExtractor<ExecutionAttributes, Response>> extractors) {
    List<AttributesExtractor<AbstractSqsRequest, Response>> result = new ArrayList<>();
    for (AttributesExtractor<ExecutionAttributes, Response> extractor : extractors) {
      result.add(
          new AttributesExtractor<AbstractSqsRequest, Response>() {
            @Override
            public void onStart(
                AttributesBuilder attributes,
                Context parentContext,
                AbstractSqsRequest sqsRequest) {
              extractor.onStart(attributes, parentContext, sqsRequest.getRequest());
            }

            @Override
            public void onEnd(
                AttributesBuilder attributes,
                Context context,
                AbstractSqsRequest sqsRequest,
                @Nullable Response response,
                @Nullable Throwable error) {
              extractor.onEnd(attributes, context, sqsRequest.getRequest(), response, error);
            }
          });
    }
    return result;
  }

  public Instrumenter<ExecutionAttributes, Response> producerInstrumenter() {
    MessagingOperationType operationType = MessagingOperationType.SEND;
    SqsAttributesGetter getter = new SqsAttributesGetter();
    AttributesExtractor<ExecutionAttributes, Response> messagingAttributeExtractor =
        messagingAttributesExtractor(getter, operationType, SEND_OPERATION_NAME);

    return createInstrumenter(
        openTelemetry,
        MessagingSpanNameExtractor.create(getter, operationType, SEND_OPERATION_NAME),
        request -> {
          SdkRequest sdkRequest =
              request.getAttribute(TracingExecutionInterceptor.SDK_REQUEST_ATTRIBUTE);
          return SqsAccess.isBatchRequest(sdkRequest)
                  && !TracingExecutionInterceptor.getBatchMessageContexts(request).isEmpty()
              ? SpanKind.CLIENT
              : SpanKind.PRODUCER;
        },
        attributesExtractorsWithLateServerAttributes(),
        singletonList(messagingAttributeExtractor),
        builder -> {
          builder.addOperationMetrics(MessagingProducerMetrics.get());
          builder.setSpanStatusExtractor(getter::extractSpanStatus);
          builder.setSchemaUrl(MessagingSchemaUrls.SCHEMA_URL);
          setMessagingSendExceptionEventExtractor(builder);
          builder.addSpanLinksExtractor((spanLinks, parentContext, request) -> {
            for (Context creationContext :
                TracingExecutionInterceptor.getBatchMessageContexts(request)) {
              SpanContext spanContext = Span.fromContext(creationContext).getSpanContext();
              spanLinks.addLink(spanContext);
            }
          });
        },
        true);
  }

  public Instrumenter<SqsCreateRequest, Void> producerCreateInstrumenter() {
    MessagingOperationType operationType = MessagingOperationType.CREATE;
    SqsCreateRequestAttributesGetter getter = new SqsCreateRequestAttributesGetter();
    return Instrumenter.<SqsCreateRequest, Void>builder(
            openTelemetry,
            INSTRUMENTATION_NAME,
            MessagingSpanNameExtractor.create(getter, operationType, CREATE_OPERATION_NAME))
        .addAttributesExtractor(
            messagingAttributesExtractor(getter, operationType, CREATE_OPERATION_NAME))
        .setSchemaUrl(MessagingSchemaUrls.SCHEMA_URL)
        .buildInstrumenter(MessagingSpanKindExtractor.create(operationType));
  }

  public Instrumenter<ExecutionAttributes, Response> settleInstrumenter() {
    MessagingOperationType operationType = MessagingOperationType.SETTLE;
    SqsAttributesGetter getter = new SqsAttributesGetter();
    AttributesExtractor<ExecutionAttributes, Response> messagingAttributeExtractor =
        messagingAttributesExtractor(getter, operationType, DELETE_OPERATION_NAME);

    return createInstrumenter(
        openTelemetry,
        MessagingSpanNameExtractor.create(getter, operationType, DELETE_OPERATION_NAME),
        MessagingSpanKindExtractor.create(operationType),
        attributesExtractorsWithLateServerAttributes(),
        singletonList(messagingAttributeExtractor),
        builder -> {
          builder.addOperationMetrics(MessagingConsumerMetrics.get());
          builder.setSchemaUrl(MessagingSchemaUrls.SCHEMA_URL);
          setMessagingSettleExceptionEventExtractor(builder);
          builder.setSpanStatusExtractor(getter::extractSpanStatus);
        },
        true);
  }

  public Instrumenter<ExecutionAttributes, Response> dynamoDbInstrumenter() {
    DynamoDbAttributesGetter getter = new DynamoDbAttributesGetter();
    return createInstrumenter(
        openTelemetry,
        AwsSdkInstrumenterFactory::spanName,
        SpanKindExtractor.alwaysClient(),
        attributesExtractors(),
        builder -> {
          builder
              .addAttributesExtractor(DbClientAttributesExtractor.create(getter))
              .addOperationMetrics(DbClientMetrics.get())
              .setSchemaUrl(DbSchemaUrls.SCHEMA_URL);
          setDbClientExceptionEventExtractor(builder);
        },
        true);
  }

  public Instrumenter<ExecutionAttributes, Response> rdsDataInstrumenter() {
    RdsDataSqlAttributesGetter getter = new RdsDataSqlAttributesGetter();
    SpanNameExtractor<ExecutionAttributes> spanNameExtractor =
        DbClientSpanNameExtractor.create(getter);
    return createInstrumenter(
        openTelemetry,
        spanNameExtractor,
        SpanKindExtractor.alwaysClient(),
        attributesExtractors(),
        builder -> {
          builder
              .addAttributesExtractor(SqlClientAttributesExtractor.create(getter))
              .addOperationMetrics(DbClientMetrics.get())
              .setSchemaUrl(DbSchemaUrls.SCHEMA_URL);
          setDbClientExceptionEventExtractor(builder);
        },
        true);
  }

  public Instrumenter<ExecutionAttributes, Response> bedrockRuntimeInstrumenter() {
    BedrockRuntimeAttributesGetter getter = new BedrockRuntimeAttributesGetter();
    return createInstrumenter(
        openTelemetry,
        GenAiSpanNameExtractor.create(getter),
        SpanKindExtractor.alwaysClient(),
        attributesExtractors(),
        builder -> {
          builder
              .addAttributesExtractor(GenAiAttributesExtractor.create(getter))
              .addAttributesExtractor(new BedrockRuntimeAttributesExtractor())
              .addOperationMetrics(GenAiClientMetrics.get())
              .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL);
          setGenAiClientInferenceExceptionEventExtractor(
              builder, BedrockRuntimeAccess::isInference);
        },
        true);
  }

  public Instrumenter<ExecutionAttributes, Response> bedrockAgentRuntimeInstrumenter(
      boolean genAiCaptureMessageContent) {
    BedrockAgentRuntimeAttributesGetter getter = new BedrockAgentRuntimeAttributesGetter();
    return createInstrumenter(
        openTelemetry,
        GenAiAgentSpanNameExtractor.create(getter),
        SpanKindExtractor.alwaysClient(),
        attributesExtractorsWithLateServerAttributes(),
        builder -> {
          builder
              .addAttributesExtractor(
                  GenAiAgentAttributesExtractor.builder(getter)
                      .setCaptureMessageContent(genAiCaptureMessageContent)
                      .build())
              .addOperationMetrics(GenAiClientAgentMetrics.get())
              .setSchemaUrl(GenAiSchemaUrls.GEN_AI_V0_1_0_SCHEMA_URL);
          setGenAiClientInvokeAgentExceptionEventExtractor(builder);
        },
        true);
  }

  public Logger eventLogger() {
    return openTelemetry
        .getLogsBridge()
        .loggerBuilder(INSTRUMENTATION_NAME)
        .setSchemaUrl(GenAiSchemaUrls.SCHEMA_URL)
        .build();
  }

  private static <REQUEST, RESPONSE> Instrumenter<REQUEST, RESPONSE> createInstrumenter(
      OpenTelemetry openTelemetry,
      SpanNameExtractor<REQUEST> spanNameExtractor,
      SpanKindExtractor<REQUEST> spanKindExtractor,
      List<? extends AttributesExtractor<? super REQUEST, ? super RESPONSE>> attributeExtractors,
      List<AttributesExtractor<REQUEST, RESPONSE>> additionalAttributeExtractors,
      Consumer<InstrumenterBuilder<REQUEST, RESPONSE>> exceptionEventCustomizer,
      boolean enabled) {

    return createInstrumenter(
        openTelemetry,
        spanNameExtractor,
        spanKindExtractor,
        attributeExtractors,
        builder -> {
          builder.addAttributesExtractors(additionalAttributeExtractors);
          exceptionEventCustomizer.accept(builder);
        },
        enabled);
  }

  private static <REQUEST, RESPONSE> Instrumenter<REQUEST, RESPONSE> createInstrumenter(
      OpenTelemetry openTelemetry,
      SpanNameExtractor<REQUEST> spanNameExtractor,
      SpanKindExtractor<REQUEST> spanKindExtractor,
      List<? extends AttributesExtractor<? super REQUEST, ? super RESPONSE>> attributeExtractors,
      Consumer<InstrumenterBuilder<REQUEST, RESPONSE>> customizer,
      boolean enabled) {

    InstrumenterBuilder<REQUEST, RESPONSE> builder =
        Instrumenter.<REQUEST, RESPONSE>builder(
                openTelemetry, INSTRUMENTATION_NAME, spanNameExtractor)
            .setSchemaUrl(SchemaUrls.V1_45_0)
            .addAttributesExtractors(attributeExtractors)
            .setEnabled(enabled);
    customizer.accept(builder);

    return builder.buildInstrumenter(spanKindExtractor);
  }

  private static String spanName(ExecutionAttributes attributes) {
    String awsServiceName = attributes.getAttribute(SdkExecutionAttribute.SERVICE_NAME);
    String awsOperation = attributes.getAttribute(SdkExecutionAttribute.OPERATION_NAME);
    return awsServiceName + "." + awsOperation;
  }
}
