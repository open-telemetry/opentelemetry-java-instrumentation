/*
 * Copyright The OpenTelemetry Authors
 * SPDX-License-Identifier: Apache-2.0
 */

package io.opentelemetry.javaagent.instrumentation.camel.v2_20;

import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType.PROCESS;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType.RECEIVE;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType.SEND;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetrySignal.CONSUMED_MESSAGES;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetryState.add;
import static io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingTelemetryState.enable;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.CamelMessageTelemetry.messageTelemetry;
import static io.opentelemetry.javaagent.instrumentation.camel.v2_20.CamelPropagationUtil.messagingPropagator;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.common.AttributesBuilder;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.instrumentation.api.incubator.semconv.db.internal.DbSchemaUrls;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingAttributesExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingAttributesGetter;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingConsumerMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingOperationType;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingProcessMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingProducerMetrics;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingSpanKindExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.MessagingSpanNameExtractor;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingProcessInstrumenterFactory;
import io.opentelemetry.instrumentation.api.incubator.semconv.messaging.internal.MessagingSchemaUrls;
import io.opentelemetry.instrumentation.api.instrumenter.AttributesExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.Instrumenter;
import io.opentelemetry.instrumentation.api.instrumenter.InstrumenterBuilder;
import io.opentelemetry.instrumentation.api.instrumenter.SpanNameExtractor;
import io.opentelemetry.instrumentation.api.instrumenter.SpanStatusExtractor;
import io.opentelemetry.instrumentation.api.semconv.http.internal.HttpSchemaUrls;
import io.opentelemetry.javaagent.instrumentation.camel.v2_20.decorators.DecoratorRegistry;
import io.opentelemetry.javaagent.instrumentation.camel.v2_20.decorators.HttpSpanDecorator;
import java.util.Map;
import javax.annotation.Nullable;
import org.apache.camel.Endpoint;
import org.apache.camel.util.StringHelper;

class CamelSingletons {

  private static final String INSTRUMENTATION_NAME = "io.opentelemetry.camel-2.20";

  private static final DecoratorRegistry registry = new DecoratorRegistry();
  private static final Instrumenter<CamelRequest, Void> instrumenter = createInstrumenter();
  private static final Instrumenter<CamelRequest, Void> httpInstrumenter =
      createInstrumenter(HttpSchemaUrls.SCHEMA_URL);
  private static final Instrumenter<CamelRequest, Void> databaseInstrumenter =
      createInstrumenter(DbSchemaUrls.SCHEMA_URL);
  private static final Instrumenter<CamelRequest, Void> messagingSendInstrumenter =
      createMessagingInstrumenter(SEND, "send", true);
  private static final Instrumenter<CamelRequest, Void> messagingPublishInstrumenter =
      createMessagingInstrumenter(SEND, "publish", true);
  // AWS SQS sends rely on the nested AWS SDK producer span to inject propagation, while Camel
  // records the messaging operation metrics.
  private static final Instrumenter<CamelRequest, Void> keylessMessagingSendInstrumenter =
      createMessagingInstrumenter(SEND, "send", false);
  private static final Instrumenter<CamelRequest, Void> messagingProcessInstrumenter =
      createMessagingInstrumenter(PROCESS, "process", true);

  private static Instrumenter<CamelRequest, Void> createInstrumenter() {
    return createInstrumenter(null);
  }

  private static Instrumenter<CamelRequest, Void> createInstrumenter(@Nullable String schemaUrl) {
    SpanNameExtractor<CamelRequest> spanNameExtractor =
        camelRequest ->
            camelRequest
                .getSpanDecorator()
                .getOperationName(
                    camelRequest.getExchange(),
                    camelRequest.getEndpoint(),
                    camelRequest.getCamelDirection());

    InstrumenterBuilder<CamelRequest, Void> builder = instrumenterBuilder(spanNameExtractor);
    if (schemaUrl != null) {
      builder.setSchemaUrl(schemaUrl);
    }
    return builder.buildInstrumenter(CamelRequest::getSpanKind);
  }

  private static Instrumenter<CamelRequest, Void> createMessagingInstrumenter(
      MessagingOperationType operationType, String operationName, boolean exposeSpanKey) {
    MessagingAttributesGetter<CamelRequest, Void> getter = new CamelMessagingAttributesGetter();
    SpanNameExtractor<CamelRequest> spanNameExtractor =
        MessagingSpanNameExtractor.create(getter, operationType, operationName);
    InstrumenterBuilder<CamelRequest, Void> builder =
        instrumenterBuilder(spanNameExtractor).setSchemaUrl(MessagingSchemaUrls.SCHEMA_URL);
    AttributesExtractor<CamelRequest, Void> attributesExtractor =
        MessagingAttributesExtractor.create(getter, operationType, operationName);
    builder.addAttributesExtractor(
        exposeSpanKey ? attributesExtractor : new KeylessAttributesExtractor(attributesExtractor));
    builder.addContextCustomizer((context, request, startAttributes) -> enable(context));

    if (operationType == SEND) {
      builder.addOperationMetrics(MessagingProducerMetrics.get());
    }
    if (operationType == PROCESS) {
      builder.addOperationMetrics(MessagingProcessMetrics.get());
      builder.addContextCustomizer((context, request, startAttributes) ->
          messageTelemetry().contains(request.getExchange().getIn(), RECEIVE, CONSUMED_MESSAGES)
              ? add(context, RECEIVE, CONSUMED_MESSAGES)
              : context);
      builder.addOperationMetrics(MessagingConsumerMetrics.getConsumedMessages());
      return MessagingProcessInstrumenterFactory.create(
          builder, messagingPropagator(), new CamelRequestGetter());
    }
    return builder.buildInstrumenter(
        MessagingSpanKindExtractor.create(
            operationType, CamelRequest::isMessagingSpanContextPropagated));
  }

  private static InstrumenterBuilder<CamelRequest, Void> instrumenterBuilder(
      SpanNameExtractor<CamelRequest> spanNameExtractor) {
    SpanStatusExtractor<CamelRequest, Void> spanStatusExtractor =
        (spanStatusBuilder, request, unused, error) -> {
          if (request.getExchange().isFailed() || isHttpErrorResponse(request)) {
            spanStatusBuilder.setStatus(StatusCode.ERROR);
          }
        };
    return Instrumenter.<CamelRequest, Void>builder(
            GlobalOpenTelemetry.get(), INSTRUMENTATION_NAME, spanNameExtractor)
        .addAttributesExtractor(new CamelAttributesExtractor())
        .setSpanStatusExtractor(spanStatusExtractor);
  }

  private static boolean isHttpErrorResponse(CamelRequest request) {
    if (!(request.getSpanDecorator() instanceof HttpSpanDecorator)) {
      return false;
    }
    CamelDirection direction = request.getCamelDirection();
    Integer statusCode =
        HttpSpanDecorator.getHttpResponseStatusCode(request.getExchange(), direction);
    // Use the server rules for inbound routes even when their spans are INTERNAL.
    int errorThreshold = direction == CamelDirection.OUTBOUND ? 400 : 500;
    return statusCode != null && (statusCode < 100 || statusCode >= errorThreshold);
  }

  static Instrumenter<CamelRequest, Void> instrumenter(CamelRequest request) {
    if (request.isMessaging()) {
      if (request.getCamelDirection() == CamelDirection.OUTBOUND) {
        if (!request.isMessagingSpanContextPropagated()) {
          return keylessMessagingSendInstrumenter;
        }
        return "publish".equals(request.getMessagingSendOperationName())
            ? messagingPublishInstrumenter
            : messagingSendInstrumenter;
      }
      return messagingProcessInstrumenter;
    }
    if (request.isDatabase()) {
      return databaseInstrumenter;
    }
    if (request.getSpanDecorator() instanceof HttpSpanDecorator) {
      return httpInstrumenter;
    }
    return instrumenter;
  }

  static SpanDecorator getSpanDecorator(Endpoint endpoint) {
    String component = "";
    String uri = endpoint.getEndpointUri();
    String[] splitUri = StringHelper.splitOnCharacter(uri, ":", 2);
    if (splitUri[1] != null) {
      component = splitUri[0];
    }
    return registry.forComponent(component);
  }

  private static final class CamelRequestGetter implements TextMapGetter<CamelRequest> {

    @Override
    public Iterable<String> keys(CamelRequest request) {
      return request.getExchange().getIn().getHeaders().keySet();
    }

    @Override
    @Nullable
    public String get(@Nullable CamelRequest request, String key) {
      if (request == null) {
        return null;
      }
      Map<String, Object> headers = request.getExchange().getIn().getHeaders();
      Object value =
          key.equals("X-Amzn-Trace-Id") ? headers.get("AWSTraceHeader") : headers.get(key);
      return value == null ? null : value.toString();
    }
  }

  private static class CamelAttributesExtractor implements AttributesExtractor<CamelRequest, Void> {

    @Override
    public void onStart(
        AttributesBuilder attributes, Context parentContext, CamelRequest camelRequest) {
      SpanDecorator spanDecorator = camelRequest.getSpanDecorator();
      spanDecorator.pre(
          attributes,
          camelRequest.getExchange(),
          camelRequest.getEndpoint(),
          camelRequest.getCamelDirection());
    }

    @Override
    public void onEnd(
        AttributesBuilder attributes,
        Context context,
        CamelRequest camelRequest,
        @Nullable Void unused,
        @Nullable Throwable error) {
      SpanDecorator spanDecorator = camelRequest.getSpanDecorator();
      spanDecorator.post(
          attributes,
          camelRequest.getExchange(),
          camelRequest.getEndpoint(),
          camelRequest.getCamelDirection());
    }
  }

  private static class KeylessAttributesExtractor
      implements AttributesExtractor<CamelRequest, Void> {

    private final AttributesExtractor<CamelRequest, Void> delegate;

    private KeylessAttributesExtractor(AttributesExtractor<CamelRequest, Void> delegate) {
      this.delegate = delegate;
    }

    @Override
    public void onStart(AttributesBuilder attributes, Context parentContext, CamelRequest request) {
      delegate.onStart(attributes, parentContext, request);
    }

    @Override
    public void onEnd(
        AttributesBuilder attributes,
        Context context,
        CamelRequest request,
        @Nullable Void unused,
        @Nullable Throwable error) {
      delegate.onEnd(attributes, context, request, null, error);
    }
  }

  private CamelSingletons() {}
}
